package com.theveloper.pixelplay.data.cache

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/**
 * A song that comes in segments (Tidal's do) is saved as those segments, one behind the other: an MP4 file in pieces.
 * The player can't seek in such a file and takes it to be as long as its first piece. What the pieces hold are the
 * frames of a FLAC file, byte for byte ("Encapsulation of FLAC in ISO Base Media File Format"): [extract] writes that
 * file, which has neither problem. Pure.
 */
internal object FlacInMp4 {
    private const val BUFFER_BYTES = 256 * 1024
    private const val MAX_INDEX_BYTES = 8L * 1024 * 1024
    private const val MAX_FRAMES_IN_A_PIECE = 100_000
    private const val MAX_FRAME_BYTES = 8 * 1024 * 1024

    /** The length of STREAMINFO, the one block of a FLAC header that has to be there. */
    private const val INFO_BYTES = 34

    /** Where STREAMINFO says how long the longest frame is, in three bytes. */
    private const val INFO_LONGEST_AT = 7

    /** Where STREAMINFO says how many samples the song has: the low half of this byte and the four after it. */
    private const val INFO_TOTAL_AT = 13
    private const val INFO_MD5_AT = 18

    /** `fLaC`, then the header of a STREAMINFO block with nothing after it but the frames. */
    private val FILE_HEAD = "fLaC".toByteArray(Charsets.ISO_8859_1) + byteArrayOf(0x80.toByte(), 0, 0, INFO_BYTES.toByte())

    /**
     * Writes the FLAC file inside [source] to [target]. False when [source] is anything else than an MP4 file in pieces
     * with one FLAC track. Throws when it is one, but not whole or not as it should be. [target] is only there after a true.
     */
    fun extract(source: File, target: File): Boolean {
        var done = false
        try {
            DataInputStream(BufferedInputStream(source.inputStream(), BUFFER_BYTES)).use { input ->
                done = Pieces(input, source.length()).writeTo(target)
            }
        } catch (e: RuntimeException) {
            // From ByteBuffer, when it is asked for more than a box holds.
            throw IOException("a box is shorter than it says", e)
        } finally {
            if (!done) target.delete()
        }
        return done
    }

    private class Box(val type: String, val bytes: Long)

    /** [info]: STREAMINFO. [usualSize]: how long a sample is when its piece doesn't say. */
    private class Track(val info: ByteArray, val usualSize: Int)

    private class Pieces(private val input: DataInputStream, private var left: Long) {
        private var frame = ByteArray(BUFFER_BYTES)
        private var frames = 0L
        private var samples = 0L

        fun writeTo(target: File): Boolean {
            val track = (if (isMp4()) track() else null) ?: return false
            target.outputStream().buffered(BUFFER_BYTES).use { out ->
                out.write(FILE_HEAD)
                out.write(track.info)
                var sizes = emptyList<Int>()
                while (true) {
                    val box = nextBox() ?: break
                    when (box.type) {
                        "moof" -> sizes = sampleSizes(read(box), track.usualSize)
                        "mdat" -> {
                            copyFrames(box, sizes, largest = track.info.u16(2), out)
                            sizes = emptyList()
                        }
                        else -> skip(box)
                    }
                }
            }
            if (frames == 0L) throw IOException("there is no music in it")
            // Only now it is known how long the song is. The header of a file in pieces may leave it open, and without it no player can seek.
            track.info.setTotal(samples)
            // "Not known": Media3 guesses from it where to look for the end of a song, and finds nothing there when the last frame is a long one.
            track.info.fill(0, INFO_LONGEST_AT, INFO_LONGEST_AT + 3)
            RandomAccessFile(target, "rw").use { file ->
                file.seek(FILE_HEAD.size.toLong())
                file.write(track.info)
                file.fd.sync()
            }
            return true
        }

        private fun isMp4(): Boolean {
            if (left < 8L) return false
            input.mark(8)
            val start = ByteArray(8).also { input.readFully(it) }
            input.reset()
            return String(start, 4, 4, Charsets.ISO_8859_1) == "ftyp"
        }

        /** The file's one track, when that is FLAC and comes in pieces. */
        private fun track(): Track? {
            while (true) {
                val box = nextBox() ?: return null
                when (box.type) {
                    "moov" -> return trackIn(read(box))
                    "moof", "mdat" -> return null
                    else -> skip(box)
                }
            }
        }

        private fun trackIn(moov: ByteBuffer): Track? {
            val usual = moov.boxes("mvex").singleOrNull()?.boxes("trex")?.singleOrNull() ?: return null
            val descriptions = moov.boxes("trak").singleOrNull()?.boxes("mdia")?.singleOrNull()?.boxes("minf")?.singleOrNull()
                ?.boxes("stbl")?.singleOrNull()?.boxes("stsd")?.singleOrNull() ?: return null
            descriptions.position(8) // version and flags, how many there are
            val flac = descriptions.boxes("fLaC").singleOrNull() ?: return null
            flac.position(28) // what every audio track says: channels, sample size, rate
            val header = flac.boxes("dfLa").singleOrNull() ?: return null
            header.position(4) // version and flags
            val block = header.getInt()
            if (block and 0x7FFFFFFF != INFO_BYTES) throw IOException("the FLAC header doesn't begin with STREAMINFO")
            val info = ByteArray(INFO_BYTES).also { header.get(it) }
            return Track(info, usualSize = usual.getInt(16))
        }

        /** How long each sample of a piece is, in bytes. */
        private fun sampleSizes(moof: ByteBuffer, usualSize: Int): List<Int> {
            val piece = moof.boxes("traf").singleOrNull() ?: throw IOException("a piece doesn't belong to one track")
            val head = piece.boxes("tfhd").singleOrNull() ?: throw IOException("a piece has no header")
            val headHas = head.getInt()
            head.getInt() // the track's number
            if (headHas and 0x1 != 0) head.getLong() // where its data begins
            if (headHas and 0x2 != 0) head.getInt() // which description
            if (headHas and 0x8 != 0) head.getInt() // duration
            val usual = if (headHas and 0x10 != 0) head.getInt() else usualSize
            return piece.boxes("trun").flatMap { run ->
                val has = run.getInt()
                val count = run.getInt()
                if (count !in 0..MAX_FRAMES_IN_A_PIECE) throw IOException("a piece of $count frames")
                if (has and 0x1 != 0) run.getInt() // where its data begins
                if (has and 0x4 != 0) run.getInt() // the first sample's flags
                List(count) {
                    if (has and 0x100 != 0) run.getInt() // duration
                    val size = if (has and 0x200 != 0) run.getInt() else usual
                    if (has and 0x400 != 0) run.getInt() // flags
                    if (has and 0x800 != 0) run.getInt() // offset in time
                    size
                }
            }
        }

        private fun copyFrames(data: Box, sizes: List<Int>, largest: Int, out: OutputStream) {
            if (sizes.any { it !in 1..MAX_FRAME_BYTES }) throw IOException("a frame of an impossible length")
            val expected = sizes.sumOf { it.toLong() }
            if (expected != data.bytes) throw IOException("a piece has ${data.bytes} bytes, its frames have $expected")
            for (size in sizes) {
                if (frame.size < size) frame = ByteArray(size)
                input.readFully(frame, 0, size)
                val length = samplesInFrame(size)
                if (length > largest) throw IOException("a frame of $length samples, where the header allows $largest")
                out.write(frame, 0, size)
                frames++
                samples += length
            }
        }

        /** How many samples the frame just read has. It has to be the song's next one. */
        private fun samplesInFrame(size: Int): Int {
            fun byte(at: Int) = if (at < size) frame[at].toInt() and 0xFF else throw IOException("a frame is cut off")
            if (byte(0) != 0xFF || byte(1) and 0xFE != 0xF8) throw IOException("something that is no FLAC frame")
            // Its number is written like a character in UTF-8, in up to seven bytes.
            var at = 4
            val first = byte(at++)
            val ones = Integer.numberOfLeadingZeros((first.inv() and 0xFF) shl 24)
            if (ones == 1 || ones > 7) throw IOException("a frame without a number")
            var number = (if (ones == 0) first else first and (0x7F shr ones)).toLong()
            repeat(ones - 1) { number = (number shl 6) or (byte(at++) and 0x3F).toLong() }
            // Frames of one length are counted themselves; when the length changes, their samples are.
            val expected = if (byte(1) and 1 == 0) frames else samples
            if (number != expected) throw IOException("frame $number where $expected should be")
            return when (val code = byte(2) shr 4) {
                0 -> throw IOException("a frame of unknown length")
                1 -> 192
                in 2..5 -> 576 shl (code - 2)
                6 -> byte(at) + 1
                7 -> ((byte(at) shl 8) or byte(at + 1)) + 1
                else -> 256 shl (code - 8)
            }
        }

        private fun nextBox(): Box? {
            if (left == 0L) return null
            if (left < 8L) throw IOException("the file ends in the middle of a box")
            val size = input.readInt().toLong() and 0xFFFFFFFFL
            val type = ByteArray(4).also { input.readFully(it) }.toString(Charsets.ISO_8859_1)
            val isLong = size == 1L
            if (isLong && left < 16L) throw IOException("the file ends in the middle of a box")
            val head = if (isLong) 16 else 8
            val whole = if (isLong) input.readLong() else if (size == 0L) left else size
            if (whole < head || whole > left) throw IOException("the file ends in the middle of a box")
            left -= whole
            return Box(type, whole - head)
        }

        private fun read(box: Box): ByteBuffer {
            if (box.bytes > MAX_INDEX_BYTES) throw IOException("a box of ${box.bytes} bytes")
            return ByteBuffer.wrap(ByteArray(box.bytes.toInt()).also { input.readFully(it) })
        }

        private fun skip(box: Box) {
            var rest = box.bytes
            while (rest > 0L) {
                val skipped = input.skip(rest)
                if (skipped <= 0L) throw IOException("the file ends in the middle of a box")
                rest -= skipped
            }
        }
    }

    /** What is in the boxes called [name] among those from here to the end. */
    private fun ByteBuffer.boxes(name: String): List<ByteBuffer> {
        val rest = slice()
        val found = ArrayList<ByteBuffer>()
        while (rest.remaining() >= 8) {
            val start = rest.position()
            val size = rest.getInt()
            val type = ByteArray(4).also { rest.get(it) }.toString(Charsets.ISO_8859_1)
            if (size < 8 || size > rest.limit() - start) throw IOException("a box is longer than the one around it")
            if (type == name) found += rest.duplicate().apply { limit(start + size) }.slice()
            rest.position(start + size)
        }
        return found
    }

    private fun ByteArray.u16(at: Int): Int = ((this[at].toInt() and 0xFF) shl 8) or (this[at + 1].toInt() and 0xFF)

    private fun ByteArray.setTotal(samples: Long) {
        val high = this[INFO_TOTAL_AT].toInt()
        val before = ((high and 0xF).toLong() shl 32) or (ByteBuffer.wrap(this).getInt(INFO_TOTAL_AT + 1).toLong() and 0xFFFFFFFFL)
        if (before == samples) return
        if (before > samples) throw IOException("the end is missing: $samples of $before samples")
        this[INFO_TOTAL_AT] = ((high and 0xF0) or ((samples shr 32).toInt() and 0xF)).toByte()
        ByteBuffer.wrap(this).putInt(INFO_TOTAL_AT + 1, samples.toInt())
        // The checksum of a song of another length is not this one's. All zeros: there is none.
        if (before != 0L) fill(0, INFO_MD5_AT, INFO_BYTES)
    }
}
