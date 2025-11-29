package top.yogiczy.mytv.core.designsystem.qrcode

import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

enum class MaterialShapeQrErrorCorrectionLevel(val level: ErrorCorrectionLevel) {
    L(ErrorCorrectionLevel.L),
    M(ErrorCorrectionLevel.M),
    Q(ErrorCorrectionLevel.Q),
    H(ErrorCorrectionLevel.H)
}