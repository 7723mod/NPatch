package top.nkbe.npatch.patch.util

import top.nkbe.nza.sign.ApkSignatureReader
import java.io.File

object ApkSignatureHelper {

    @JvmStatic
    fun toChars(mSignature: ByteArray): CharArray {
        return ApkSignatureReader.toChars(mSignature)
    }

    /**
     * Extracts raw DER-encoded certificate byte arrays from the APK signing blocks (v3, v2, v1).
     */
    @JvmStatic
    fun getApkSignatures(apkFilePath: String): List<ByteArray>? {
        return ApkSignatureReader.getApkSignatures(File(apkFilePath))
    }

    /**
     * Returns the hex-encoded string of the first signer certificate (matching Android's Signature.toCharsString()).
     */
    @JvmStatic
    fun getApkSignInfo(apkFilePath: String): String? {
        return ApkSignatureReader.getApkSignInfo(File(apkFilePath))
    }
}
