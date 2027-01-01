package io.github.gladtbam.koi.player.engine

import kotlin.math.roundToInt

/**
 * 解码 PGS 字幕的一组组画面（display set），数据是 Matroska 里的写法：一段接一段，每段是类型 1 字节、长度 2 字节、内容。
 *
 * Media3 的 PgsParser 一组里只认一张图片，画面上同时有两处字幕（上面的招牌和下面的对白）时，只画出后一张，还放在前一张的
 * 位置上；它也不记住前面给过的图片和调色板，只换颜色来淡入淡出的几组画面什么都画不出来。这里都按格式的规定来：
 * 图片和调色板一直有效，到新的一段（[EPOCH_START]、[ACQUISITION_POINT]）开始时才清掉。
 *
 * 颜色和 FFmpeg 一样换算：高清画布按 BT.709，标清的按 BT.601，亮度从 16–235 展开。
 * 坏数据只跳过坏的那一张，不抛异常。只在一个线程上用。
 */
internal class PgsDecoder {
    /** [data] 是宽高后面的游程编码，可能分几段给。 */
    private class Picture(val width: Int, val height: Int, size: Int) {
        val data = ByteArray(size)
        var filled = 0
    }

    /** [given] 是给出过的颜色：给的是透明时，也不能当作没给。 */
    private class Palette {
        val colors = IntArray(COLORS)
        val given = BooleanArray(COLORS)
    }

    private class Placed(val picture: Int, val x: Int, val y: Int, val crop: Crop?)

    private class Crop(val x: Int, val y: Int, val width: Int, val height: Int)

    private val pictures = HashMap<Int, Picture>()
    private val palettes = HashMap<Int, Palette>()

    /** 从一段的中间读起时差的，见 [fillFrom]。自己读到的在后面，以自己的为准。 */
    private var earlierPictures: Map<Int, Picture> = emptyMap()
    private var earlierPalettes: Map<Int, Palette> = emptyMap()
    private var planeWidth = 0
    private var planeHeight = 0
    private var palette = 0
    private var placed: List<Placed> = emptyList()

    /** 开始读以来见过一段的开头。没见过的话，前面给过的图片和调色板还差着。 */
    private var complete = false

    /** 跳转以后：前面给过的都不算了。 */
    fun reset() {
        clear()
        complete = false
    }

    private fun clear() {
        pictures.clear()
        palettes.clear()
        earlierPictures = emptyMap()
        earlierPalettes = emptyMap()
        placed = emptyList()
    }

    /** 从一段的中间读起时，差的图片和调色板从 [earlier] 里补上，它读的是前面那几组。它每多读一组都要再补一次。 */
    fun fillFrom(earlier: PgsDecoder) {
        if (complete) return
        earlierPictures = HashMap(earlier.pictures)
        earlierPalettes = HashMap(earlier.palettes)
    }

    /**
     * 读一组画面，返回要显示的图片；清屏的那组是空的。[render] 为 false 时只记住里面的图片和调色板，不解码，返回空的：
     * 跳转时路过的那些不用显示，后面的却可能接着用。
     */
    fun decode(data: ByteArray, offset: Int, length: Int, render: Boolean = true): List<PgsImage> {
        placed = emptyList()
        val end = offset + length
        var position = offset
        while (end - position >= SEGMENT_HEADER) {
            val size = data.u16(position + 1)
            val body = position + SEGMENT_HEADER
            if (size > end - body) break
            when (data.u8(position)) {
                SEGMENT_PALETTE -> readPalette(data, body, size)
                SEGMENT_PICTURE -> readPicture(data, body, size)
                SEGMENT_COMPOSITION -> readComposition(data, body, size)
                SEGMENT_END -> break
            }
            position = body + size
        }
        return if (render) placed.mapNotNull(::render) else emptyList()
    }

    private fun readComposition(data: ByteArray, at: Int, size: Int) {
        if (size < COMPOSITION_HEADER) return
        planeWidth = data.u16(at)
        planeHeight = data.u16(at + 2)
        if (data.u8(at + 7).startsEpoch) {
            clear()
            complete = true
        }
        palette = data.u8(at + 9)
        val count = data.u8(at + 10)
        val objects = ArrayList<Placed>(count)
        var position = at + COMPOSITION_HEADER
        for (index in 0 until minOf(count, MAX_OBJECTS)) {
            if (position + OBJECT_BYTES > at + size) break
            val cropped = data.u8(position + 3) and FLAG_CROPPED != 0
            if (cropped && position + OBJECT_BYTES + CROP_BYTES > at + size) break
            val crop = if (cropped) {
                val from = position + OBJECT_BYTES
                Crop(data.u16(from), data.u16(from + 2), data.u16(from + 4), data.u16(from + 6))
            } else {
                null
            }
            objects += Placed(data.u16(position), data.u16(position + 4), data.u16(position + 6), crop)
            position += OBJECT_BYTES + if (cropped) CROP_BYTES else 0
        }
        placed = objects
    }

    /** 一个调色板。同一个编号再给时只换给出的几个颜色。 */
    private fun readPalette(data: ByteArray, at: Int, size: Int) {
        if (size < PALETTE_HEADER) return
        val target = palettes.getOrPut(data.u8(at), ::Palette)
        // 先后没有规定，画布多大这时可能还不知道，以标清为界按已经知道的算
        val hd = planeHeight == 0 || planeHeight > SD_HEIGHT
        for (entry in at + PALETTE_HEADER..at + size - COLOR_BYTES step COLOR_BYTES) {
            val index = data.u8(entry)
            target.given[index] = true
            target.colors[index] = color(
                luma = data.u8(entry + 1),
                cr = data.u8(entry + 2),
                cb = data.u8(entry + 3),
                alpha = data.u8(entry + 4),
                hd = hd,
            )
        }
    }

    private fun color(luma: Int, cr: Int, cb: Int, alpha: Int, hd: Boolean): Int {
        val y = (luma - 16) * 255f / 219
        val u = (cb - 128) * 255f / 224
        val v = (cr - 128) * 255f / 224
        val red = y + (if (hd) 1.5748f else 1.402f) * v
        val green = y - (if (hd) 0.1873f else 0.3441f) * u - (if (hd) 0.4681f else 0.7141f) * v
        val blue = y + (if (hd) 1.8556f else 1.772f) * u
        fun Float.channel() = roundToInt().coerceIn(0, 255)
        return (alpha shl 24) or (red.channel() shl 16) or (green.channel() shl 8) or blue.channel()
    }

    private fun readPicture(data: ByteArray, at: Int, size: Int) {
        if (size < PICTURE_HEADER) return
        val id = data.u16(at)
        var from = at + PICTURE_HEADER
        if (data.u8(at + 3) and FLAG_FIRST != 0) {
            pictures.remove(id)
            if (size < FIRST_PICTURE_HEADER) return
            // 写着的总长度包括宽高的 4 个字节
            val total = (data.u8(from) shl 16 or data.u16(from + 1)) - 4
            val width = data.u16(from + 3)
            val height = data.u16(from + 5)
            // 宽高写坏了时最大到 65535×65535，一张就要十几 GB
            if (width == 0 || height == 0 || width * height.toLong() > MAX_PIXELS) return
            if (total <= 0 || total + pictures.values.sumOf { it.data.size } > MAX_STORED_BYTES) return
            pictures[id] = Picture(width, height, total)
            from = at + FIRST_PICTURE_HEADER
        }
        val picture = pictures[id] ?: return
        val count = minOf(at + size - from, picture.data.size - picture.filled)
        data.copyInto(picture.data, picture.filled, from, from + count)
        picture.filled += count
    }

    private fun render(placed: Placed): PgsImage? {
        val picture = pictures[placed.picture] ?: earlierPictures[placed.picture] ?: return null
        val colors = colors(palette) ?: return null
        // 没收全的不画，画出来也是半截
        if (planeWidth == 0 || planeHeight == 0 || picture.filled < picture.data.size) return null
        val pixels = pixels(picture, colors)
        val crop = placed.crop ?: return image(placed, picture.width, picture.height, pixels)
        val width = minOf(crop.width, picture.width - crop.x)
        val height = minOf(crop.height, picture.height - crop.y)
        if (width <= 0 || height <= 0) return null
        val cropped = IntArray(width * height)
        for (row in 0 until height) {
            val from = (crop.y + row) * picture.width + crop.x
            pixels.copyInto(cropped, row * width, from, from + width)
        }
        return image(placed, width, height, cropped)
    }

    private fun colors(id: Int): IntArray? {
        val own = palettes[id]
        val earlier = earlierPalettes[id]
        if (own == null || earlier == null) return (own ?: earlier)?.colors
        return IntArray(COLORS) { if (own.given[it]) own.colors[it] else earlier.colors[it] }
    }

    private fun image(placed: Placed, width: Int, height: Int, pixels: IntArray) =
        PgsImage(placed.x, placed.y, width, height, planeWidth, planeHeight, pixels)

    /**
     * 展开游程编码。不是 0 的字节是一个点的颜色；0 后面跟着：0 是这一行结束，否则低 6 位是长度，
     * 第 7 位表示长度多一个字节，第 8 位表示后面还有颜色，没有时是 0 号颜色。
     */
    private fun pixels(picture: Picture, colors: IntArray): IntArray {
        val pixels = IntArray(picture.width * picture.height)
        val data = picture.data
        var from = 0
        var row = 0
        var column = 0
        while (from < data.size && row < picture.height) {
            var color = data.u8(from++)
            var run = 1
            if (color == 0) {
                if (from >= data.size) break
                val flags = data.u8(from++)
                if (flags == 0) {
                    row++
                    column = 0
                    continue
                }
                run = flags and 0x3F
                if (flags and 0x40 != 0) {
                    if (from >= data.size) break
                    run = run shl 8 or data.u8(from++)
                }
                if (flags and 0x80 != 0) {
                    if (from >= data.size) break
                    color = data.u8(from++)
                }
            }
            // 一行写多了的不要，不能画到下一行去
            val until = minOf(column + run, picture.width)
            pixels.fill(colors[color], row * picture.width + column, row * picture.width + until)
            column = until
        }
        return pixels
    }

    companion object {
        /** 一组画面的开头这么多字节，[continuesEarlier] 看这些就够了。 */
        const val START_BYTES = 14

        /**
         * 以 [start] 开头的这一组画面接着前面几组：不是一段的开头。要显示的（[shown]）正好是清屏的那组时，
         * 用不着前面的；路过的清屏不一样，清掉的只是画面，它前面给过的图片后面还能用。
         */
        fun continuesEarlier(start: ByteArray, shown: Boolean): Boolean = start.size >= START_BYTES &&
            start.u8(0) == SEGMENT_COMPOSITION && start.u16(1) >= COMPOSITION_HEADER &&
            !start.u8(SEGMENT_HEADER + 7).startsEpoch && (!shown || start.u8(SEGMENT_HEADER + 10) > 0)

        private val Int.startsEpoch: Boolean get() = this and (EPOCH_START or ACQUISITION_POINT) != 0

        private fun ByteArray.u8(at: Int): Int = this[at].toInt() and 0xFF

        private fun ByteArray.u16(at: Int): Int = (u8(at) shl 8) or u8(at + 1)

        /** 这一组画面的状态，在 PCS 段内容的第 8 个字节：新的一段开始，或者重新给全所有内容。都不是时接着用前面的。 */
        const val EPOCH_START = 0x80
        const val ACQUISITION_POINT = 0x40

        private const val SEGMENT_PALETTE = 0x14
        private const val SEGMENT_PICTURE = 0x15
        private const val SEGMENT_COMPOSITION = 0x16
        private const val SEGMENT_END = 0x80
        private const val SEGMENT_HEADER = 3

        /** 画布宽高 4 字节、帧率 1、编号 2、状态 1、只换调色板 1、调色板 1、图片数 1。 */
        private const val COMPOSITION_HEADER = 11

        /** 每张图片：编号 2 字节、窗口 1、标志 1、位置 4；裁剪过的再跟着裁剪的位置和大小 8 字节。 */
        private const val OBJECT_BYTES = 8
        private const val CROP_BYTES = 8
        private const val FLAG_CROPPED = 0x80

        /** 格式规定一组最多放两张。 */
        private const val MAX_OBJECTS = 2

        private const val PALETTE_HEADER = 2
        private const val COLOR_BYTES = 5
        private const val COLORS = 256
        private const val SD_HEIGHT = 576

        /** 编号 2 字节、版本 1、标志 1；第一段接着是总长度 3、宽 2、高 2。 */
        private const val PICTURE_HEADER = 4
        private const val FIRST_PICTURE_HEADER = 11
        private const val FLAG_FIRST = 0x80

        /** 4K 画面那么大。PGS 的画面最大 1920×1080，留些余地。 */
        private const val MAX_PIXELS = 3840 * 2160

        /** 记着的图片一共最多这么大，编码过的。实际的一段里只有几百 KB。 */
        private const val MAX_STORED_BYTES = 8 * 1024 * 1024
    }
}
