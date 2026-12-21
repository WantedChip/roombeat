package com.roombeat.app.session

import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.roombeat.app.network.NetworkInterfaceHelper
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Encapsulated session coordinates embedded within the QR code payload.
 *
 * Example JSON:
 * `{ "code": "849201", "host": "192.168.1.5", "port": 8080, "session": "room-123" }`
 */
@Serializable
data class QrSessionPayload(
    @SerialName("code") val code: String,
    @SerialName("host") val host: String,
    @SerialName("port") val port: Int,
    @SerialName("session") val session: String
)

/**
 * Typed error reasons produced when validating or parsing a scanned room QR payload.
 */
enum class QrParseError {
    EMPTY,
    MALFORMED,
    INVALID_PIN,
    INVALID_HOST,
    LOOPBACK_HOST,
    INVALID_PORT,
    MISSING_SESSION
}

/**
 * Structured result from [QrMatrixGenerator.parseSessionPayloadResult].
 */
sealed class QrParseResult {
    data class Success(val payload: QrSessionPayload) : QrParseResult()
    data class Error(val error: QrParseError, val message: String) : QrParseResult()
}

/**
 * QR Code encoder and payload serializer for RoomBeat local network sessions.
 *
 * Provides:
 * - Safe host payload creation guaranteeing a real non-loopback LAN IPv4 address.
 * - High-contrast black-and-white [Bitmap] generation for Compose Image rendering.
 * - Pure 2D boolean array [Array<BooleanArray>] generation for JVM unit testing and Canvas rendering.
 * - Fail-safe JSON payload serialization and structured parsing with typed errors.
 */
object QrMatrixGenerator {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    /**
     * Builds a valid [QrSessionPayload] for a host session using a real LAN IPv4 address.
     * Returns `null` if the device has no active Wi-Fi/Hotspot IP, if the host is loopback,
     * or if the PIN / port / session ID is invalid.
     */
    fun createHostPayload(
        pin: String,
        port: Int,
        sessionId: String,
        host: String? = NetworkInterfaceHelper.resolveBestHostAddress()
    ): QrSessionPayload? {
        if (!PinGenerator.isValidPin(pin)) return null
        if (host.isNullOrBlank() || NetworkInterfaceHelper.isLoopbackOrAnyLocal(host)) return null
        if (port !in 1..65535) return null
        if (sessionId.isBlank()) return null
        return QrSessionPayload(
            code = pin,
            host = host.trim(),
            port = port,
            session = sessionId.trim()
        )
    }

    /**
     * Serializes a [QrSessionPayload] into a compact JSON string.
     */
    fun encodeSessionPayload(payload: QrSessionPayload): String {
        return json.encodeToString(payload)
    }

    /**
     * Parses a scanned QR string into a structured [QrParseResult] with clear typed errors.
     * Strictly rejects blank, loopback (`127.x.x.x`), or unspecified (`0.0.0.0`) hosts.
     */
    fun parseSessionPayloadResult(rawJson: String?): QrParseResult {
        if (rawJson.isNullOrBlank()) {
            return QrParseResult.Error(QrParseError.EMPTY, "QR code is empty.")
        }
        val payload = try {
            json.decodeFromString<QrSessionPayload>(rawJson.trim())
        } catch (_: Throwable) {
            return QrParseResult.Error(
                QrParseError.MALFORMED,
                "This QR code is not a valid RoomBeat room invite."
            )
        }

        if (!PinGenerator.isValidPin(payload.code)) {
            return QrParseResult.Error(
                QrParseError.INVALID_PIN,
                "Room code in QR invite is invalid."
            )
        }
        if (payload.host.isBlank()) {
            return QrParseResult.Error(
                QrParseError.INVALID_HOST,
                "QR invite is missing the host network address."
            )
        }
        if (NetworkInterfaceHelper.isLoopbackOrAnyLocal(payload.host)) {
            return QrParseResult.Error(
                QrParseError.LOOPBACK_HOST,
                "Host is not connected to a shared Wi-Fi or hotspot network."
            )
        }
        if (payload.port !in 1..65535) {
            return QrParseResult.Error(
                QrParseError.INVALID_PORT,
                "Room port in QR invite is invalid."
            )
        }
        if (payload.session.isBlank()) {
            return QrParseResult.Error(
                QrParseError.MISSING_SESSION,
                "QR invite is missing session details."
            )
        }
        return QrParseResult.Success(payload.copy(host = payload.host.trim()))
    }

    /**
     * Safely deserializes a JSON string into a [QrSessionPayload].
     * Returns null if the JSON is malformed, missing fields, invalid, or contains a loopback host.
     */
    fun parseSessionPayload(rawJson: String?): QrSessionPayload? {
        return (parseSessionPayloadResult(rawJson) as? QrParseResult.Success)?.payload
    }

    /**
     * Encodes raw text into a ZXing [BitMatrix].
     */
    fun encodeToBitMatrix(
        content: String,
        width: Int = 512,
        height: Int = 512,
        margin: Int = 1
    ): BitMatrix {
        require(content.isNotBlank()) { "QR content must not be blank" }
        require(width > 0 && height > 0) { "QR dimensions must be positive ($width x $height)" }

        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to margin
        )

        val writer = QRCodeWriter()
        return writer.encode(content, BarcodeFormat.QR_CODE, width, height, hints)
    }

    /**
     * Generates a 2D boolean matrix representation of the QR code (true = black module, false = white background).
     * Fully compatible with host JVM unit tests without Android SDK stubs.
     */
    fun generateMatrix(
        payload: QrSessionPayload,
        size: Int = 512
    ): Array<BooleanArray> {
        return generateMatrix(encodeSessionPayload(payload), size)
    }

    /**
     * Generates a 2D boolean matrix for arbitrary string content.
     */
    fun generateMatrix(
        content: String,
        size: Int = 512
    ): Array<BooleanArray> {
        val bitMatrix = encodeToBitMatrix(content, size, size)
        val width = bitMatrix.width
        val height = bitMatrix.height
        return Array(height) { y ->
            BooleanArray(width) { x ->
                bitMatrix.get(x, y)
            }
        }
    }

    /**
     * Generates an Android [Bitmap] representing the QR code.
     *
     * @param payload Session payload to encode.
     * @param size Width and height in pixels.
     * @param onColor Color for dark QR modules (default black: 0xFF000000).
     * @param offColor Color for light QR background (default white: 0xFFFFFFFF).
     */
    fun generateBitmap(
        payload: QrSessionPayload,
        size: Int = 512,
        onColor: Int = 0xFF000000.toInt(),
        offColor: Int = 0xFFFFFFFF.toInt()
    ): Bitmap {
        return generateBitmap(encodeSessionPayload(payload), size, onColor, offColor)
    }

    /**
     * Generates an Android [Bitmap] representing arbitrary string content.
     */
    fun generateBitmap(
        content: String,
        size: Int = 512,
        onColor: Int = 0xFF000000.toInt(),
        offColor: Int = 0xFFFFFFFF.toInt()
    ): Bitmap {
        val bitMatrix = encodeToBitMatrix(content, size, size)
        val width = bitMatrix.width
        val height = bitMatrix.height
        val pixels = IntArray(width * height)

        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                pixels[rowOffset + x] = if (bitMatrix.get(x, y)) onColor else offColor
            }
        }

        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }
}
