package com.alfred.camx.editor

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import com.alfred.camx.imaging.LookTexture
import com.alfred.camx.imaging.LookTweaks
import com.alfred.camx.imaging.Lut
import com.alfred.camx.imaging.PhotoProcessor
import java.io.File
import java.io.IOException
import java.util.UUID
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Bộ lọc người dùng tự lưu.
 *
 * @param base bộ lọc có sẵn mà nó dựa vào, hoặc null nếu là tệp `.cube` nhập từ ngoài.
 */
data class CustomLook(val id: String, val name: String, val base: BuiltInLook?, val tweaks: LookTweaks = LookTweaks())

/** Bộ lọc đã dựng, sẵn sàng áp lên ảnh. */
class ReadyLook(val lut: Lut, val texture: LookTexture)

/** Lưu bộ lọc tự tạo, và dựng bảng màu cho mọi bộ lọc. */
class LookLibrary(context: Context) {
    private val preferences = context.getSharedPreferences("looks", Context.MODE_PRIVATE)
    private val cubeDirectory = File(context.filesDir, "looks")

    fun load(): List<CustomLook> {
        val text = preferences.getString(LOOKS, null) ?: return emptyList()
        return try {
            val array = JSONArray(text)
            (0 until array.length()).mapNotNull { read(array.getJSONObject(it)) }
        } catch (e: JSONException) {
            Log.w(TAG, "Cannot read saved looks", e)
            emptyList()
        }
    }

    private fun read(json: JSONObject): CustomLook? {
        val id = json.getString("id")
        val name = json.getString("name")
        if (!json.has("base")) return CustomLook(id, name, null).takeIf { cubeFile(id).exists() }
        val base = BuiltInLook.find(json.getString("base")) ?: return null
        // JSON không ghi được NaN, nên chỗ trống được lưu thành null.
        val values = json.getJSONArray("tweaks").let { array ->
            (0 until array.length()).map { array.optDouble(it, Double.NaN).toFloat() }
        }
        return LookTweaks.fromFloats(values)?.let { CustomLook(id, name, base, it) }
    }

    fun save(looks: List<CustomLook>) {
        val array = JSONArray()
        for (look in looks) {
            val json = JSONObject().put("id", look.id).put("name", look.name)
            if (look.base != null) {
                val values = look.tweaks.toFloats().map { if (it.isNaN()) JSONObject.NULL else it.toDouble() }
                json.put("base", look.base.id).put("tweaks", JSONArray(values))
            }
            array.put(json)
        }
        preferences.edit { putString(LOOKS, array.toString()) }
    }

    fun newId(): String = "my-" + UUID.randomUUID()

    /** Nhập tệp `.cube`. Trả về null nếu tệp không hợp lệ. Chậm, không gọi từ main thread. */
    @Throws(IOException::class)
    fun importCube(name: String, content: ByteArray): CustomLook? {
        if (PhotoProcessor.parseCube(content) == null) return null
        val look = CustomLook(newId(), name, null)
        cubeDirectory.mkdirs()
        cubeFile(look.id).writeBytes(content)
        return look
    }

    fun deleteFiles(look: CustomLook) {
        if (look.base == null) cubeFile(look.id).delete()
    }

    /** Dựng bảng màu. [size] chỉ có tác dụng với công thức, tệp `.cube` giữ nguyên cỡ của nó. */
    fun prepare(look: CustomLook?, builtIn: BuiltInLook?, tweaks: LookTweaks, size: Int): ReadyLook? {
        val base = builtIn ?: look?.base
        if (base != null) {
            return ReadyLook(PhotoProcessor.bakeLook(base.id, tweaks, size), PhotoProcessor.lookTexture(base.id, tweaks))
        }
        val content = try {
            cubeFile(look?.id ?: return null).readBytes()
        } catch (e: IOException) {
            Log.w(TAG, "Cannot read an imported look", e)
            return null
        }
        return PhotoProcessor.parseCube(content)?.let { ReadyLook(it, LookTexture()) }
    }

    private fun cubeFile(id: String) = File(cubeDirectory, "$id.cube")

    private companion object {
        const val TAG = "CamX"
        const val LOOKS = "looks"
    }
}
