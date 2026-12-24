# On-Device ML Models — Sources & Licenses (DXR Animation Phase 8.1)

All models listed below are redistributed unmodified inside `app/src/main/assets/models/`
and execute 100% locally on the device via Google MediaPipe Tasks Vision (`0.10.35`).
No user photographs are uploaded to any server.

## 1. Pose Landmarker (Lite, float16)
- **Local asset path:** `models/pose_landmarker_lite.task`
- **Source URL:** `https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_lite/float16/latest/pose_landmarker_lite.task`
- **Byte size:** `5,777,746` bytes (~5.6 MB)
- **SHA-256:** `59929e1d1ee95287735ddd833b19cf4ac46d29bc7afddbbf6753c459690d574a`
- **License:** Apache License 2.0 (Google LLC / MediaPipe)
- **Outputs:** 33 normalized body & face reference landmarks with `visibility` and `presence` scores.

## 2. Selfie Multiclass Image Segmenter (256x256, float32)
- **Local asset path:** `models/selfie_multiclass_256x256.tflite`
- **Source URL:** `https://storage.googleapis.com/mediapipe-models/image_segmenter/selfie_multiclass_256x256/float32/latest/selfie_multiclass_256x256.tflite`
- **Byte size:** `16,371,837` bytes (~15.6 MB)
- **SHA-256:** `c6748b1253a99067ef71f7e26ca71096cd449baefa8f101900ea23016507e0e0`
- **License:** Apache License 2.0 (Google LLC / MediaPipe)
- **Outputs:** 6 semantic classes (`0` background, `1` hair, `2` body-skin, `3` face-skin, `4` clothes, `5` accessories/others) plus per-class confidence masks.

## License Text
Licensed under the Apache License, Version 2.0. You may obtain a copy of the License at:
http://www.apache.org/licenses/LICENSE-2.0
