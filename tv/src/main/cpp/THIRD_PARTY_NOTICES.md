# Video enhancement native components

The native frame backend uses the following upstream components and model distributions:

- Tencent ncnn, MIT License: <https://github.com/Tencent/ncnn>
- RIFE ncnn Vulkan model and reference implementation, MIT License: <https://github.com/nihui/rife-ncnn-vulkan>
- Anime4K GLSL shader adaptation, MIT License: <https://github.com/bloc97/Anime4K>
- Real-ESRGAN ncnn model assets from RealSR-NCNN-Android's `1.11.1` release. The
  application verifies the pinned archive SHA-256 before extracting the two model files:
  <https://github.com/tumuyan/RealSR-NCNN-Android>

The application does not redistribute the neural model files in the APK. They are downloaded
on demand into the app-private model directory after the user selects the corresponding VOD
backend. The Anime4K shader is compiled into the GLES renderer and is only a lightweight DoG
line-deblur pass, not the Anime4K CNN family.
