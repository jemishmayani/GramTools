package com.insula.gramtools.core.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** An ARGB color. Stored in JSON as "#AARRGGBB". */
@Serializable(with = ColorSerializer::class)
@JvmInline
value class Color(val argb: Int) {
    fun toHex(): String = "#%08X".format(argb)

    override fun toString(): String = toHex()

    companion object {
        val Black = Color(0xFF000000.toInt())
        val White = Color(0xFFFFFFFF.toInt())
        val Transparent = Color(0)

        private val HexPattern = Regex("^#[0-9A-Fa-f]{8}$")

        fun fromHex(hex: String): Color {
            require(HexPattern.matches(hex)) { "Color must be #AARRGGBB, was \"$hex\"" }
            return Color(hex.substring(1).toLong(16).toInt())
        }
    }
}

object ColorSerializer : KSerializer<Color> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("com.insula.gramtools.Color", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: Color) = encoder.encodeString(value.toHex())

    override fun deserialize(decoder: Decoder): Color {
        val text = decoder.decodeString()
        return try {
            Color.fromHex(text)
        } catch (e: IllegalArgumentException) {
            throw SerializationException(e.message, e)
        }
    }
}
