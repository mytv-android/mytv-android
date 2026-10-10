package com.github.mytv.android.ui.screensold.videoplayer

/**
 * AMD FidelityFX Super Resolution 1.x spatial upscaling shader.
 *
 * This is a GLES 2.0-compatible port of the AMD FSR 1 EASU kernel. The
 * official implementation uses textureGather on APIs that expose it; GLES
 * 2.0 uses the equivalent 12 explicit source samples instead. RCAS is kept
 * in the final presentation shader so the two-pass EASU -> RCAS sequence is
 * preserved.
 *
 * Portions are derived from AMD FidelityFX FSR 1.x, Copyright (c) 2021
 * Advanced Micro Devices, Inc. All rights reserved. The AMD implementation
 * is available under the MIT license. See:
 * https://github.com/GPUOpen-Effects/FidelityFX-FSR
 */
internal object Fsr1Shaders {
    const val EASU_FRAGMENT_SHADER = """
        #extension GL_OES_EGL_image_external : require
        #ifdef GL_FRAGMENT_PRECISION_HIGH
        precision highp float;
        #else
        precision mediump float;
        #endif

        uniform samplerExternalOES uInputTexture;
        uniform mat4 uTexMatrix;
        uniform vec2 uInputSize;
        uniform vec2 uOutputSize;
        varying vec2 vTexCoord;

        float safeReciprocal(float value) {
            if (abs(value) < 0.000001) {
                return value < 0.0 ? -1000000.0 : 1000000.0;
            }
            return 1.0 / value;
        }

        vec3 sampleInputPixel(vec2 pixel) {
            vec2 texCoord = (pixel + vec2(0.5)) / uInputSize;
            texCoord = (uTexMatrix * vec4(texCoord, 0.0, 1.0)).xy;
            return texture2D(uInputTexture, texCoord).rgb;
        }

        float lumaTimesTwo(vec3 color) {
            return color.b * 0.5 + (color.r * 0.5 + color.g);
        }

        void easuTap(
            inout vec3 accumulatedColor,
            inout float accumulatedWeight,
            vec2 offset,
            vec2 direction,
            vec2 lengthScale,
            float negativeLobe,
            float clipPoint,
            vec3 color
        ) {
            vec2 rotatedOffset = vec2(
                offset.x * direction.x + offset.y * direction.y,
                offset.x * (-direction.y) + offset.y * direction.x
            );
            rotatedOffset *= lengthScale;
            float distanceSquared = min(dot(rotatedOffset, rotatedOffset), clipPoint);

            // Modified fast Lanczos2 approximation used by AMD FSR EASU.
            float base = 0.4 * distanceSquared - 1.0;
            float window = negativeLobe * distanceSquared - 1.0;
            base *= base;
            window *= window;
            base = 1.5625 * base - 0.5625;
            float weight = base * window;
            accumulatedColor += color * weight;
            accumulatedWeight += weight;
        }

        void easuSet(
            inout vec2 direction,
            inout float lengthValue,
            vec2 fractionalPosition,
            float bilinearS,
            float bilinearT,
            float bilinearU,
            float bilinearV,
            float lumaA,
            float lumaB,
            float lumaC,
            float lumaD,
            float lumaE
        ) {
            float weight = 0.0;
            if (bilinearS > 0.5) {
                weight = (1.0 - fractionalPosition.x) * (1.0 - fractionalPosition.y);
            }
            if (bilinearT > 0.5) {
                weight = fractionalPosition.x * (1.0 - fractionalPosition.y);
            }
            if (bilinearU > 0.5) {
                weight = (1.0 - fractionalPosition.x) * fractionalPosition.y;
            }
            if (bilinearV > 0.5) {
                weight = fractionalPosition.x * fractionalPosition.y;
            }

            float differenceDC = lumaD - lumaC;
            float differenceCB = lumaC - lumaB;
            float lengthX = max(abs(differenceDC), abs(differenceCB));
            lengthX = safeReciprocal(max(lengthX, 0.000001));
            float directionX = lumaD - lumaB;
            direction.x += directionX * weight;
            lengthX = min(abs(directionX) * lengthX, 1.0);
            lengthValue += lengthX * lengthX * weight;

            float differenceEC = lumaE - lumaC;
            float differenceCA = lumaC - lumaA;
            float lengthY = max(abs(differenceEC), abs(differenceCA));
            lengthY = safeReciprocal(max(lengthY, 0.000001));
            float directionY = lumaE - lumaA;
            direction.y += directionY * weight;
            lengthY = min(abs(directionY) * lengthY, 1.0);
            lengthValue += lengthY * lengthY * weight;
        }

        void main() {
            // gl_FragCoord is at half-pixel centers; EASU works with integer
            // output pixel positions and computes the source-space position.
            vec2 outputPixel = floor(gl_FragCoord.xy);
            vec2 sourceToOutput = uInputSize / uOutputSize;
            vec2 sourcePosition = outputPixel * sourceToOutput +
                0.5 * sourceToOutput - 0.5;
            vec2 sourceIntegerPosition = floor(sourcePosition);
            vec2 fractionalPosition = sourcePosition - sourceIntegerPosition;

            // EASU's 12 source taps:
            //       b c
            //   e f g h
            //   i j k l
            //       n o
            vec3 b = sampleInputPixel(sourceIntegerPosition + vec2(0.0, -1.0));
            vec3 c = sampleInputPixel(sourceIntegerPosition + vec2(1.0, -1.0));
            vec3 e = sampleInputPixel(sourceIntegerPosition + vec2(-1.0, 0.0));
            vec3 f = sampleInputPixel(sourceIntegerPosition + vec2(0.0, 0.0));
            vec3 g = sampleInputPixel(sourceIntegerPosition + vec2(1.0, 0.0));
            vec3 h = sampleInputPixel(sourceIntegerPosition + vec2(2.0, 0.0));
            vec3 i = sampleInputPixel(sourceIntegerPosition + vec2(-1.0, 1.0));
            vec3 j = sampleInputPixel(sourceIntegerPosition + vec2(0.0, 1.0));
            vec3 k = sampleInputPixel(sourceIntegerPosition + vec2(1.0, 1.0));
            vec3 l = sampleInputPixel(sourceIntegerPosition + vec2(2.0, 1.0));
            vec3 n = sampleInputPixel(sourceIntegerPosition + vec2(0.0, 2.0));
            vec3 o = sampleInputPixel(sourceIntegerPosition + vec2(1.0, 2.0));

            float bL = lumaTimesTwo(b);
            float cL = lumaTimesTwo(c);
            float eL = lumaTimesTwo(e);
            float fL = lumaTimesTwo(f);
            float gL = lumaTimesTwo(g);
            float hL = lumaTimesTwo(h);
            float iL = lumaTimesTwo(i);
            float jL = lumaTimesTwo(j);
            float kL = lumaTimesTwo(k);
            float lL = lumaTimesTwo(l);
            float nL = lumaTimesTwo(n);
            float oL = lumaTimesTwo(o);

            vec2 direction = vec2(0.0);
            float lengthValue = 0.0;
            easuSet(direction, lengthValue, fractionalPosition,
                1.0, 0.0, 0.0, 0.0, bL, eL, fL, gL, jL);
            easuSet(direction, lengthValue, fractionalPosition,
                0.0, 1.0, 0.0, 0.0, cL, fL, gL, hL, kL);
            easuSet(direction, lengthValue, fractionalPosition,
                0.0, 0.0, 1.0, 0.0, fL, iL, jL, kL, nL);
            easuSet(direction, lengthValue, fractionalPosition,
                0.0, 0.0, 0.0, 1.0, gL, jL, kL, lL, oL);

            float directionLength = dot(direction, direction);
            if (directionLength < 1.0 / 32768.0) {
                direction = vec2(1.0, 0.0);
            } else {
                direction *= 1.0 / sqrt(directionLength);
            }

            lengthValue *= 0.5;
            lengthValue *= lengthValue;
            float stretch = dot(direction, direction) /
                max(max(abs(direction.x), abs(direction.y)), 0.000001);
            vec2 lengthScale = vec2(
                1.0 + (stretch - 1.0) * lengthValue,
                1.0 - 0.5 * lengthValue
            );
            float negativeLobe = 0.5 + (0.25 - 0.04 - 0.5) * lengthValue;
            float clipPoint = safeReciprocal(negativeLobe);

            // Limit the Lanczos negative lobe to the nearest 2x2 source area.
            vec3 minimumColor = min(min(f, g), min(j, k));
            vec3 maximumColor = max(max(f, g), max(j, k));
            vec3 accumulatedColor = vec3(0.0);
            float accumulatedWeight = 0.0;
            easuTap(accumulatedColor, accumulatedWeight,
                vec2(0.0, -1.0) - fractionalPosition, direction,
                lengthScale, negativeLobe, clipPoint, b);
            easuTap(accumulatedColor, accumulatedWeight,
                vec2(1.0, -1.0) - fractionalPosition, direction,
                lengthScale, negativeLobe, clipPoint, c);
            easuTap(accumulatedColor, accumulatedWeight,
                vec2(-1.0, 1.0) - fractionalPosition, direction,
                lengthScale, negativeLobe, clipPoint, i);
            easuTap(accumulatedColor, accumulatedWeight,
                vec2(0.0, 1.0) - fractionalPosition, direction,
                lengthScale, negativeLobe, clipPoint, j);
            easuTap(accumulatedColor, accumulatedWeight,
                vec2(0.0, 0.0) - fractionalPosition, direction,
                lengthScale, negativeLobe, clipPoint, f);
            easuTap(accumulatedColor, accumulatedWeight,
                vec2(-1.0, 0.0) - fractionalPosition, direction,
                lengthScale, negativeLobe, clipPoint, e);
            easuTap(accumulatedColor, accumulatedWeight,
                vec2(1.0, 1.0) - fractionalPosition, direction,
                lengthScale, negativeLobe, clipPoint, k);
            easuTap(accumulatedColor, accumulatedWeight,
                vec2(2.0, 1.0) - fractionalPosition, direction,
                lengthScale, negativeLobe, clipPoint, l);
            easuTap(accumulatedColor, accumulatedWeight,
                vec2(2.0, 0.0) - fractionalPosition, direction,
                lengthScale, negativeLobe, clipPoint, h);
            easuTap(accumulatedColor, accumulatedWeight,
                vec2(1.0, 0.0) - fractionalPosition, direction,
                lengthScale, negativeLobe, clipPoint, g);
            easuTap(accumulatedColor, accumulatedWeight,
                vec2(1.0, 2.0) - fractionalPosition, direction,
                lengthScale, negativeLobe, clipPoint, o);
            easuTap(accumulatedColor, accumulatedWeight,
                vec2(0.0, 2.0) - fractionalPosition, direction,
                lengthScale, negativeLobe, clipPoint, n);

            vec3 upscaled = accumulatedColor /
                max(accumulatedWeight, 0.000001);
            gl_FragColor = vec4(clamp(upscaled, minimumColor, maximumColor), 1.0);
        }
    """
}
