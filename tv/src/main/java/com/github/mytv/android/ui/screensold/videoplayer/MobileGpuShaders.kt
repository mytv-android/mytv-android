package com.github.mytv.android.ui.screensold.videoplayer

/**
 * GLES2-compatible mobile-GPU enhancement passes.
 *
 * SGSR1 is represented by a 12-tap spatial filter with edge-aware sharpening.
 * SGSR2 and Arm ASR use the same spatial reconstruction plus a same-coordinate
 * temporal history fallback. The shared player Surface has no depth or motion
 * vector attachments, so these two paths deliberately reject history from the
 * current/history difference instead of pretending that motion compensation is
 * available. They remain useful on static content, but can ghost on motion.
 *
 * The shader is an independent GLES fallback and is not the Qualcomm SGSR or
 * Arm ASR SDK implementation. Qualcomm SGSR is distributed under BSD-3-Clause;
 * Arm ASR is derived from FSR2 and normally expects additional temporal inputs.
 */
internal object MobileGpuShaders {
    const val SGSR_FRAGMENT_SHADER = """
        #extension GL_OES_EGL_image_external : require
        #ifdef GL_FRAGMENT_PRECISION_HIGH
        precision highp float;
        #else
        precision mediump float;
        #endif

        uniform samplerExternalOES uInputTexture;
        uniform sampler2D uHistoryTexture;
        uniform mat4 uTexMatrix;
        uniform vec2 uInputSize;
        uniform vec2 uOutputSize;
        uniform int uMode;
        uniform int uHasHistory;
        varying vec2 vTexCoord;

        const float LUMA_R = 0.299;
        const float LUMA_G = 0.587;
        const float LUMA_B = 0.114;

        vec3 sampleInputPixel(vec2 pixel) {
            vec2 clampedPixel = clamp(pixel, vec2(0.0), uInputSize - vec2(1.0));
            vec2 texCoord = (clampedPixel + vec2(0.5)) / uInputSize;
            texCoord = (uTexMatrix * vec4(texCoord, 0.0, 1.0)).xy;
            return texture2D(uInputTexture, texCoord).rgb;
        }

        // Positive compact kernel: it keeps the 12-tap mobile path stable on
        // mediump-only GLES implementations while the adaptive step restores
        // edge contrast without introducing a broad ringing halo.
        float lanczosLikeWeight(float distance) {
            float x = abs(distance);
            if (x >= 2.0) return 0.0;
            float x2 = x * x;
            return (1.0 - 0.5 * x2) * (1.0 - 0.25 * x2);
        }

        vec3 weightedTap(
            vec2 basePixel,
            vec2 fraction,
            vec2 offset,
            inout float totalWeight
        ) {
            float weight = lanczosLikeWeight(offset.x - fraction.x) *
                lanczosLikeWeight(offset.y - fraction.y);
            totalWeight += weight;
            return sampleInputPixel(basePixel + offset) * weight;
        }

        vec3 spatialUpscale(vec2 outputPixel) {
            vec2 sourcePosition = (outputPixel + vec2(0.5)) *
                (uInputSize / uOutputSize) - vec2(0.5);
            vec2 basePixel = floor(sourcePosition);
            vec2 fraction = sourcePosition - basePixel;
            float totalWeight = 0.0;
            vec3 accumulated = vec3(0.0);

            // Four rows by four columns, with the four corner taps outside
            // the 2x3 support omitted: twelve explicit texture reads.
            accumulated += weightedTap(basePixel, fraction, vec2(-1.0, -1.0), totalWeight);
            accumulated += weightedTap(basePixel, fraction, vec2( 0.0, -1.0), totalWeight);
            accumulated += weightedTap(basePixel, fraction, vec2( 1.0, -1.0), totalWeight);
            accumulated += weightedTap(basePixel, fraction, vec2( 2.0, -1.0), totalWeight);
            accumulated += weightedTap(basePixel, fraction, vec2(-1.0,  0.0), totalWeight);
            accumulated += weightedTap(basePixel, fraction, vec2( 0.0,  0.0), totalWeight);
            accumulated += weightedTap(basePixel, fraction, vec2( 1.0,  0.0), totalWeight);
            accumulated += weightedTap(basePixel, fraction, vec2( 2.0,  0.0), totalWeight);
            accumulated += weightedTap(basePixel, fraction, vec2(-1.0,  1.0), totalWeight);
            accumulated += weightedTap(basePixel, fraction, vec2( 0.0,  1.0), totalWeight);
            accumulated += weightedTap(basePixel, fraction, vec2( 1.0,  1.0), totalWeight);
            accumulated += weightedTap(basePixel, fraction, vec2( 2.0,  1.0), totalWeight);

            return accumulated / max(totalWeight, 0.0001);
        }

        vec3 edgeAwareSpatial(vec2 outputPixel) {
            vec2 sourcePosition = (outputPixel + vec2(0.5)) *
                (uInputSize / uOutputSize) - vec2(0.5);
            vec2 centerPixel = floor(sourcePosition);
            vec3 center = sampleInputPixel(centerPixel);
            vec3 left = sampleInputPixel(centerPixel + vec2(-1.0, 0.0));
            vec3 right = sampleInputPixel(centerPixel + vec2(1.0, 0.0));
            vec3 up = sampleInputPixel(centerPixel + vec2(0.0, 1.0));
            vec3 down = sampleInputPixel(centerPixel + vec2(0.0, -1.0));
            vec3 minimumColor = min(center, min(min(left, right), min(up, down)));
            vec3 maximumColor = max(center, max(max(left, right), max(up, down)));
            vec3 lowPass = (center * 4.0 + left + right + up + down) / 8.0;
            float edge = max(
                max(abs(dot(left - right, vec3(LUMA_R, LUMA_G, LUMA_B))),
                    abs(dot(up - down, vec3(LUMA_R, LUMA_G, LUMA_B)))),
                0.0
            );
            float strength = clamp(0.10 + edge * 0.75, 0.10, 0.28);
            vec3 spatial = spatialUpscale(outputPixel);
            return clamp(spatial + (spatial - lowPass) * strength, minimumColor, maximumColor);
        }

        float temporalDifference(vec3 current, vec3 history) {
            return dot(abs(current - history), vec3(0.25, 0.60, 0.15));
        }

        void main() {
            vec2 outputPixel = floor(gl_FragCoord.xy);
            vec2 outputUv = clamp((outputPixel + vec2(0.5)) / uOutputSize, vec2(0.0), vec2(1.0));
            vec3 current = edgeAwareSpatial(outputPixel);

            if (uMode != 1 && uHasHistory == 1) {
                vec3 history = texture2D(uHistoryTexture, outputUv).rgb;
                float difference = temporalDifference(current, history);
                float stable = 1.0 - smoothstep(0.012, 0.16, difference);
                // SGSR2 retains a little more stable history; the ASR fallback
                // is more conservative because it has no depth or motion data.
                float baseHistoryWeight = uMode == 2 ? 0.68 : 0.56;
                float historyWeight = baseHistoryWeight * stable;
                vec2 sourcePosition = (outputPixel + vec2(0.5)) *
                    (uInputSize / uOutputSize) - vec2(0.5);
                vec2 centerPixel = floor(sourcePosition);
                vec3 center = sampleInputPixel(centerPixel);
                vec3 left = sampleInputPixel(centerPixel + vec2(-1.0, 0.0));
                vec3 right = sampleInputPixel(centerPixel + vec2(1.0, 0.0));
                vec3 up = sampleInputPixel(centerPixel + vec2(0.0, 1.0));
                vec3 down = sampleInputPixel(centerPixel + vec2(0.0, -1.0));
                vec3 minimumColor = min(center, min(min(left, right), min(up, down)));
                vec3 maximumColor = max(center, max(max(left, right), max(up, down)));
                vec3 clippedHistory = clamp(history, minimumColor, maximumColor);
                current = mix(current, clippedHistory, historyWeight);
            }

            gl_FragColor = vec4(clamp(current, 0.0, 1.0), 1.0);
        }
    """
}
