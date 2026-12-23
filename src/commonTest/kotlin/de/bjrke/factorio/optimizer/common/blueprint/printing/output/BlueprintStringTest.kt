package de.bjrke.factorio.optimizer.common.blueprint.printing.output

import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class BlueprintStringTest {

    @Test
    fun base64MatchesTheRfc4648Vectors() =
        assertTableOf(
            "" to "",
            "M" to "TQ==",
            "Ma" to "TWE=",
            "Man" to "TWFu",
            "Many" to "TWFueQ==",
        ) { (plain, encoded) ->
            assertEquals(encoded, base64Encode(plain.encodeToByteArray()))
        }

    @Test
    fun adler32MatchesTheKnownValue() {
        // Adler-32 of "abc" is the canonical example value
        assertEquals(0x024D0127, adler32("abc".encodeToByteArray()))
    }

    @Test
    fun theStreamStartsWithTheZlibHeader() {
        val stream = zlibStored("hello".encodeToByteArray())
        assertAll(
            { assertEquals(0x78, stream[0].toInt() and 0xFF) },
            { assertEquals(0x01, stream[1].toInt() and 0xFF) },
        )
    }

    @Test
    fun aBlueprintStringMatchesAKnownAnswer() {
        val string = blueprintString("""{"blueprint":{"item":"blueprint"}}""")
        assertEquals("0eAEBIgDd/3siYmx1ZXByaW50Ijp7Iml0ZW0iOiJibHVlcHJpbnQifX3ZSgyK", string)
    }

    @Test
    fun storedBlocksCoverEmptyAndChunkBoundaries() {
        val empty = zlibStored(ByteArray(0))
        val chunked = zlibStored(ByteArray(65_536))

        assertAll(
            {
                assertContentEquals(
                    byteArrayOf(0x78, 0x01, 0x01, 0, 0, 0xFF.toByte(), 0xFF.toByte(), 0, 0, 0, 1),
                    empty,
                )
            },
            { assertEquals(65_552, chunked.size) },
            {
                assertContentEquals(
                    byteArrayOf(0, 0xFF.toByte(), 0xFF.toByte(), 0, 0),
                    chunked.copyOfRange(2, 7),
                )
            },
            {
                assertContentEquals(
                    byteArrayOf(1, 1, 0, 0xFE.toByte(), 0xFF.toByte()),
                    chunked.copyOfRange(65_542, 65_547),
                )
            },
        )
    }
}
