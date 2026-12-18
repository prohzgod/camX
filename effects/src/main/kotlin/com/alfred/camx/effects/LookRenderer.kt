package com.alfred.camx.effects

import com.alfred.camx.analysis.FaceMesh
import com.alfred.camx.analysis.MaskBytes
import kotlin.math.hypot
import kotlin.math.pow

/** Các ảnh vùng của một khuôn mặt, đã nằm trên GPU. */
internal class FaceLayers(private val gl: Gl, val maps: FaceMaps) {
    val base = gl.upload(maps.base)
    val eyes = gl.upload(maps.eyes)
    val light = gl.upload(maps.light)
    val props = maps.props?.let { gl.upload(it.bitmap) }

    fun release() = listOfNotNull(base, eyes, light, props).forEach(gl::delete)
}

/** Một khuôn mặt ở vị trí [now], tô bằng các ảnh vùng vẽ từ lần nhận diện gần nhất. */
internal class PlacedFace(val now: FaceMesh, val layers: FaceLayers)

/** Người đứng ở đâu trong khung hình, 0..1. [feet] lớn hơn 1 là không thấy chân. */
internal class Standing(val centerY: Float, val feet: Float) {
    companion object {
        val NOBODY = Standing(0.58f, 2f)
    }
}

internal fun standingIn(mask: MaskBytes): Standing {
    var sum = 0L
    var count = 0
    var lowest = -1
    for (row in 0 until mask.height step 2) {
        for (column in 0 until mask.width step 2) {
            if (mask.bytes.get(row * mask.width + column).toInt() and 0xFF < 128) continue
            sum += row
            count++
            lowest = row
        }
    }
    if (count == 0) return Standing.NOBODY
    val feet = (lowest + 1f) / mask.height
    // Người bị cắt ở mép dưới thì không thấy sàn, cả nền đều ở xa.
    return Standing(sum.toFloat() / count / mask.height, if (feet > 0.95f) 2f else feet)
}

/** Độ nhòe của nền theo cạnh dài của ảnh. Kéo đều tay thì mắt thấy tăng đều, nên không theo đường thẳng. */
internal fun blurRadius(amount: Float): Float = 0.05f * amount.pow(1.3f)

/**
 * Đưa [Look] vào một khung hình. Ảnh trung gian được giữ lại dùng cho khung sau.
 *
 * @param samples số mẫu mỗi điểm khi xóa phông. Nhiều hơn thì mịn hơn và chậm hơn.
 */
internal class LookRenderer(private val gl: Gl, private val samples: Int) {
    private val layers = HashMap<String, Layer>()
    private var evenMatte = false

    fun layer(name: String, width: Int, height: Int): Layer {
        val old = layers[name]
        if (old != null && old.width == width && old.height == height) return old
        old?.let(gl::delete)
        return gl.newLayer(width, height).also { layers[name] = it }
    }

    /**
     * @param mask mặt nạ thô từ model, cùng chiều với [frame].
     * @param steady 0..1, giữ lại bao nhiêu mặt nạ của khung trước cho mép khỏi rung.
     */
    fun render(
        frame: Texture,
        mask: Texture?,
        standing: Standing,
        faces: List<PlacedFace>,
        look: Look,
        steady: Float = 0f,
    ): Texture {
        val width = frame.width
        val height = frame.height
        val portrait = look.portrait
        var image = frame
        for ((index, face) in faces.withIndex()) {
            if (!portrait.skin.isOff || !portrait.makeup.isOff) image = beautify(image, frame, face, portrait, "beauty${index % 2}")
        }
        val matte = if (look.needsMask && mask != null) refine(frame, mask, steady) else null
        var edge = matte?.texture
        if (!portrait.shape.isOff) {
            for ((index, face) in faces.withIndex()) {
                image = reshape(image, width, height, face.now, portrait.shape, "shape${index % 2}")
                // Mép người dời theo mặt, nên mặt nạ cũng phải dời.
                edge = edge?.let { reshape(it, it.width, it.height, face.now, portrait.shape, "edge${index % 2}") }
            }
        }
        val miniature = look.filter == Filter.MINIATURE
        // Nền mờ mà không thấy ai thì để nguyên, đừng làm mờ cả ảnh.
        val blurred = portrait.blursBackdrop && edge != null && !miniature
        val needsFinish = miniature || blurred || edge != null || portrait.light != PortraitLight.NATURAL
        if (needsFinish) image = finish(image, edge, standing, look, blurred, miniature)
        if (look.prop != Prop.NONE) image = addProps(image, faces)
        if (look.tone != Tone.NONE) {
            val out = layer("tone", width, height)
            gl.draw("tone", out, "image" to image) {
                set("size", width.toFloat(), height.toFloat())
                set("tone", look.tone.ordinal)
                set("seed", (System.nanoTime() % 1000) / 10f)
            }
            image = out.texture
        }
        if (look.filter == Filter.PLANET) {
            val out = layer("planet", width, height)
            gl.draw("planet", out, "image" to image) {
                set("size", width.toFloat(), height.toFloat())
                set("turn", 0f)
            }
            image = out.texture
        }
        return image
    }

    private fun addProps(frame: Texture, faces: List<PlacedFace>): Texture {
        var image = frame
        faces.forEachIndexed { index, face ->
            val map = face.layers.maps.props ?: return@forEachIndexed
            val texture = face.layers.props ?: return@forEachIndexed
            val out = layer("props${index % 2}", frame.width, frame.height)
            gl.draw("props", out, "image" to image, "props" to texture) {
                matrix3("toMap", mapMatrix(fit(face.now, map.mesh, frame.aspectRatio), map.box, frame.aspectRatio))
            }
            image = out.texture
        }
        return image
    }

    private fun beautify(image: Texture, frame: Texture, face: PlacedFace, look: PortraitLook, name: String): Texture {
        val width = frame.width
        val height = frame.height
        val aspect = frame.aspectRatio
        val now = face.now
        val faceWidth = hypot((now.x(454) - now.x(234)) * aspect, now.y(454) - now.y(234))
        // Chỉ làm mịn quanh mặt, phần còn lại của khung hình không dùng tới.
        val box = boxOf(now, aspect)
        val region = Region(box.left / aspect, box.top, (box.left + box.width) / aspect, box.top + box.height)
        val half = 2
        fun soft(step: Int) = layer("soft$step", width / half, height / half)
        val reach = faceWidth * 0.034f
        val strides = listOf(
            reach / aspect to 0f,
            0f to reach,
            reach * 0.5f / aspect to reach * 0.5f,
            -reach * 0.5f / aspect to reach * 0.5f,
        )
        var source = image
        strides.forEachIndexed { step, (x, y) ->
            gl.draw("smooth", soft(step), "image" to source, region = region) { set("stride", x, y) }
            source = soft(step).texture
        }
        val maps = face.layers.maps
        val place = mapMatrix(fit(now, maps.mesh, aspect), maps.box, aspect)
        val out = layer(name, width, height)
        gl.draw(
            "beauty", out, "image" to image, "soft" to source,
            "base" to face.layers.base, "eyes" to face.layers.eyes, "light" to face.layers.light,
        ) {
            matrix3("toMap", place)
            set("smoothing", look.skin.smooth)
            set("brightness", look.skin.bright)
            set("evenness", look.skin.even)
            set("bags", look.skin.bags)
            set("lips", look.makeup.lips.color, look.makeup.lips.amount)
            set("blush", look.makeup.blush.color, look.makeup.blush.amount)
            set("shadow", look.makeup.shadow.color, look.makeup.shadow.amount)
            set("liner", look.makeup.liner)
            set("brows", look.makeup.brows)
            set("glow", look.makeup.glow)
            set3("tone", maps.tone)
        }
        return out.texture
    }

    private fun refine(frame: Texture, mask: Texture, steady: Float): Layer {
        evenMatte = !evenMatte
        val width = frame.width / 2
        val height = frame.height / 2
        val out = layer("matte$evenMatte", width, height)
        val before = layer("matte${!evenMatte}", width, height)
        gl.draw("matte", out, "image" to frame, "mask" to mask, "before" to before.texture) {
            set("cell", 1.3f / mask.width, 1.3f / mask.height)
            set("keep", steady)
        }
        return out
    }

    private fun reshape(image: Texture, width: Int, height: Int, face: FaceMesh, shape: FaceShape, name: String): Texture {
        val w = width.toFloat()
        val h = height.toFloat()
        val span = hypot((face.x(454) - face.x(234)) * w, (face.y(454) - face.y(234)) * h)
        val eyes = FloatArray(8)
        FacePoint.EYE_CORNERS.forEachIndexed { side, (outer, inner) ->
            eyes[side * 4] = (face.x(outer) + face.x(inner)) / 2 * w
            eyes[side * 4 + 1] = (face.y(outer) + face.y(inner)) / 2 * h
            eyes[side * 4 + 2] = span * 0.19f
        }
        val upX = (face.x(FacePoint.FOREHEAD) - face.x(FacePoint.CHIN)) * w
        val upY = (face.y(FacePoint.FOREHEAD) - face.y(FacePoint.CHIN)) * h
        val length = hypot(upX, upY).coerceAtLeast(1f)
        val out = layer(name, width, height)
        gl.draw("reshape", out, "image" to image) {
            set("size", w, h)
            set4("eye", eyes)
            set("chin", face.x(FacePoint.CHIN) * w, face.y(FacePoint.CHIN) * h)
            set("up", upX / length, upY / length)
            set("span", span)
            set("slim", shape.slim)
            set("widen", shape.eyes)
        }
        return out.texture
    }

    private fun finish(
        image: Texture,
        edge: Texture?,
        standing: Standing,
        look: Look,
        blurred: Boolean,
        miniature: Boolean,
    ): Texture {
        val width = image.width
        val height = image.height
        val portrait = look.portrait
        val person = edge ?: nobody()
        var back = image
        if (blurred || miniature) {
            val radius = if (miniature) height * 0.022f else height * blurRadius(portrait.blur)
            val layer = layer("back", width / 2, height / 2)
            gl.draw("bokeh", layer, "image" to image, "mask" to person, samples = samples) {
                set("size", width.toFloat(), height.toFloat())
                set("radius", radius)
                set("disc", if (miniature || portrait.backdrop == Backdrop.SOFT) 0f else 1f)
                set("swirl", if (!miniature && portrait.backdrop == Backdrop.SWIRL) 1f else 0f)
                set("feet", standing.feet)
                set("band", if (miniature) standing.centerY else -1f)
            }
            back = layer.texture
        }
        val out = layer("finish", width, height)
        val hasPerson = edge != null
        gl.draw("finish", out, "image" to image, "back" to back, "mask" to person) {
            set("size", width.toFloat(), height.toFloat())
            set("blurred", if (blurred) 1f else 0f)
            set("miniature", if (miniature) 1f else 0f)
            set("wall", portrait.wall, if (portrait.backdrop == Backdrop.WALL && hasPerson) 1f else 0f)
            set("pattern", portrait.wallPattern.ordinal)
            // Sân khấu mà chưa thấy người thì cả khung sẽ tối đen, nên đợi.
            val light = if (hasPerson || !portrait.light.needsPerson) portrait.light else PortraitLight.NATURAL
            set("light", light.ordinal)
            set("amount", portrait.lightAmount)
            set("popColor", if (look.filter == Filter.KEEP_PERSON_COLOR && hasPerson) 1f else 0f)
        }
        return out.texture
    }

    private fun nobody(): Texture = layer("nobody", 4, 4).texture

    fun release() {
        layers.values.forEach(gl::delete)
        layers.clear()
    }
}
