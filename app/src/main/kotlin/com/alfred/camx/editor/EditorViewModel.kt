package com.alfred.camx.editor

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.alfred.camx.CameraSettingsStore
import com.alfred.camx.LocationSource
import com.alfred.camx.PhotoFiles
import com.alfred.camx.R
import com.alfred.camx.effects.PhotoStudio
import com.alfred.camx.imaging.Geometry
import com.alfred.camx.imaging.LookTexture
import com.alfred.camx.imaging.LookTweaks
import com.alfred.camx.imaging.PhotoProcessor
import com.alfred.camx.pixelSize
import com.alfred.camx.stamp.ShotInfo
import com.alfred.camx.stamp.Stamp
import com.alfred.camx.stamp.StampField
import com.alfred.camx.stamp.StampStore
import com.alfred.camx.stamp.StampStyle
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class EditorTab(@get:StringRes val label: Int, @get:DrawableRes val icon: Int) {
    LOOKS(R.string.tab_looks, R.drawable.ic_looks),
    PORTRAIT(R.string.tab_portrait, R.drawable.ic_portrait),
    LIGHT(R.string.tab_light, R.drawable.ic_sun),
    DETAIL(R.string.tab_detail, R.drawable.ic_detail),
    CROP(R.string.tab_crop, R.drawable.ic_crop),
    COLLAGE(R.string.tab_collage, R.drawable.ic_collage),
    STAMP(R.string.tab_stamp, R.drawable.ic_stamp),
}

/** Thông báo ngắn. [photo] là ảnh vừa lưu, để người dùng bấm vào xem. */
data class EditorMessage(@get:StringRes val text: Int, val argument: Any? = null, val photo: Uri? = null)

data class EditorState(
    val edit: Edit = Edit(),
    val hasPhoto: Boolean = false,
    val loading: Boolean = false,
    val saving: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val tab: EditorTab = EditorTab.LOOKS,
    val ratio: CropRatio = CropRatio.FREE,
    /** Đang mở bảng tùy chỉnh bộ lọc. */
    val tuning: Boolean = false,
    val customLooks: List<CustomLook> = emptyList(),
    /** Đã tìm mà không thấy ai trong ảnh. */
    val nobody: Boolean = false,
    val message: EditorMessage? = null,
) {
    val customLook: CustomLook? get() = customLooks.firstOrNull { it.id == edit.lookId }

    /** Hoàn tác có thể đưa về một bộ lọc tự tạo đã bị xóa, lúc đó coi như không có bộ lọc. */
    val hasLook: Boolean get() = customLook != null || edit.lookId?.let(BuiltInLook::find) != null
}

/** @param wholeFrame ảnh chưa cắt, để khung cắt vẽ đè lên đúng chỗ. */
class Preview(val image: ImageBitmap, val wholeFrame: Boolean)

class EditorViewModel(application: Application) : AndroidViewModel(application) {
    private val files = PhotoFiles(application)
    private val library = LookLibrary(application)
    private val stampStore = StampStore(application)
    private val location = LocationSource(application)
    private val studio = PhotoStudio(application)
    private val portraits = PortraitLayer(studio)
    private val showTimings = CameraSettingsStore(application).load().measurements

    private var history = History(Edit())

    /** Bản chỉnh đã lưu gần nhất. Null nếu ảnh được tạo trong app và chưa lưu lần nào. */
    private var savedEdit: Edit? = history.current
    private var savedCollage: Collage? = null
    private var photo: LoadedPhoto? = null
    private var loadJob: Job? = null
    private var thumbnailJob: Job? = null
    private var showOriginal = false

    private val _state = MutableStateFlow(EditorState(customLooks = library.load()))
    val state: StateFlow<EditorState> = _state.asStateFlow()

    private val _preview = MutableStateFlow<Preview?>(null)
    val preview: StateFlow<Preview?> = _preview.asStateFlow()

    /** Ảnh thu nhỏ theo id bộ lọc. Id rỗng là ảnh không có bộ lọc. */
    private val _thumbnails = MutableStateFlow<Map<String, ImageBitmap>>(emptyMap())
    val thumbnails: StateFlow<Map<String, ImageBitmap>> = _thumbnails.asStateFlow()

    private val _collage = MutableStateFlow(Collage())
    val collage: StateFlow<Collage> = _collage.asStateFlow()

    private data class RenderRequest(
        val photo: LoadedPhoto,
        val edit: Edit,
        val customLook: CustomLook?,
        val wholeFrame: Boolean,
        val draft: Boolean,
    )

    /** Chỉ giữ yêu cầu mới nhất: kéo nhanh hơn tốc độ dựng thì các bước giữa được bỏ qua. */
    private val requests = MutableStateFlow<RenderRequest?>(null)

    init {
        viewModelScope.launch(Dispatchers.Default) {
            val renderer = EditRenderer(application, library)
            // Mỗi lượt dùng tối đa 2 bản (ảnh và dấu), cộng bản màn hình đang giữ của lượt trước.
            val pool = BitmapPool(size = 6)
            requests.filterNotNull().collect { request ->
                try {
                    val source = if (request.draft) request.photo.draft else request.photo.preview
                    val image = renderer.render(
                        source = portraits.apply(request.photo, source, request.edit.portrait),
                        edit = request.edit,
                        customLook = request.customLook,
                        lutSize = if (request.draft) PhotoProcessor.FAST_LUT else PhotoProcessor.FULL_LUT,
                        wholeFrame = request.wholeFrame,
                        allocate = pool::take,
                    )
                    _preview.value = Preview(image.asImageBitmap(), request.wholeFrame)
                    val people = request.photo.people
                    _state.update { it.copy(nobody = people != null && !people.hasPerson && !people.hasFace) }
                } catch (e: RuntimeException) {
                    Log.e(TAG, "Cannot render the preview", e)
                }
            }
        }
    }

    // region Mở ảnh

    fun open(uri: Uri) = load { LoadedPhoto.open(files, uri) }

    private fun load(read: () -> LoadedPhoto) {
        loadJob?.cancel()
        _state.update { it.copy(loading = true, message = null) }
        loadJob = viewModelScope.launch {
            try {
                start(withContext(Dispatchers.Default) { read() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Ảnh hỏng, đã bị xóa, hoặc app khác thu lại quyền đọc.
                Log.w(TAG, "Cannot open photo", e)
                _state.update { it.copy(loading = false, message = EditorMessage(R.string.error_open_photo)) }
            }
        }
    }

    private fun start(loaded: LoadedPhoto) {
        photo = loaded
        // Kiểu dấu giữ như lần trước nhưng để tắt, người dùng tự bật khi cần.
        val edit = Edit(
            stamp = stampStore.load().copy(style = StampStyle.NONE),
            info = loaded.info.copy(text = loaded.info.text.ifEmpty(stampStore::loadText)),
        )
        history = History(edit)
        savedEdit = edit.takeIf { loaded.isInGallery }
        _collage.value = Collage()
        savedCollage = null
        _state.update {
            it.copy(
                hasPhoto = true,
                loading = false,
                ratio = CropRatio.FREE,
                tab = if (it.tab == EditorTab.COLLAGE) EditorTab.LOOKS else it.tab,
                tuning = false,
            )
        }
        publish(edit)
        refreshThumbnails()
    }

    // endregion

    // region Chỉnh sửa

    /** Đổi tạm khi đang kéo. Gọi [commit] khi thả tay để ghi thành một bước hoàn tác. */
    fun change(transform: (Edit) -> Edit) {
        _state.update { it.copy(edit = transform(it.edit)) }
        requestRender(draft = true)
    }

    fun commit() = record(_state.value.edit)

    /** Đổi và ghi luôn thành một bước, dùng cho nút bấm. */
    fun edit(transform: (Edit) -> Edit) = record(transform(_state.value.edit))

    private fun record(edit: Edit) {
        val geometryChanged = edit.geometry != history.current.geometry
        history = history.record(edit)
        stampStore.save(edit.stamp, edit.info.text)
        publish(edit)
        if (geometryChanged) refreshThumbnails()
    }

    fun undo() = travel(history.undo())

    fun redo() = travel(history.redo())

    private fun travel(to: History) {
        val geometryChanged = to.current.geometry != history.current.geometry
        history = to
        publish(to.current)
        if (geometryChanged) refreshThumbnails()
    }

    fun reset() {
        _state.update { it.copy(ratio = CropRatio.FREE, tuning = false) }
        edit { Edit(stamp = it.stamp.copy(style = StampStyle.NONE), info = it.info) }
    }

    private fun publish(edit: Edit) {
        _state.update {
            it.copy(edit = edit, canUndo = history.canUndo, canRedo = history.canRedo)
        }
        requestRender(draft = false)
    }

    private fun requestRender(draft: Boolean) {
        val photo = photo ?: return
        val state = _state.value
        val edit = if (showOriginal) Edit(geometry = state.edit.geometry) else state.edit
        val wholeFrame = state.tab == EditorTab.CROP
        val request = RenderRequest(
            photo = photo,
            // Kéo khung cắt không đổi ảnh phía dưới, nên bỏ vùng cắt ra để khỏi dựng lại.
            edit = if (wholeFrame) edit.copy(geometry = edit.geometry.copy(crop = Geometry().crop)) else edit,
            customLook = state.customLook,
            wholeFrame = wholeFrame,
            draft = draft,
        )
        // Đã có bản sắc nét của đúng yêu cầu này thì không dựng lại bản nhẹ.
        if (draft && requests.value == request.copy(draft = false)) return
        requests.value = request
    }

    fun setShowOriginal(show: Boolean) {
        showOriginal = show
        requestRender(draft = false)
    }

    fun selectTab(tab: EditorTab) {
        _state.update { it.copy(tab = tab, tuning = false) }
        if (tab == EditorTab.COLLAGE) startCollage()
        requestRender(draft = false)
    }

    // endregion

    // region Cắt và xoay

    fun setRatio(ratio: CropRatio) {
        val photo = photo ?: return
        _state.update { it.copy(ratio = ratio) }
        val within = ratio.within(_state.value.edit.geometry.frameSize(photo.size)) ?: return
        edit { it.copy(geometry = it.geometry.copy(crop = it.geometry.crop.fitted(within))) }
    }

    /** Tỉ lệ đang khóa trong hệ 0..1 của ảnh, hoặc null nếu tự do. */
    fun lockedRatio(): Float? =
        photo?.let { _state.value.ratio.within(_state.value.edit.geometry.frameSize(it.size)) }

    fun turn(right: Boolean) {
        _state.update { it.copy(ratio = it.ratio.turned()) }
        edit { it.copy(geometry = if (right) it.geometry.turnedRight() else it.geometry.turnedLeft()) }
    }

    // endregion

    // region Bộ lọc

    fun selectLook(id: String?) {
        val tweaks = _state.value.customLooks.firstOrNull { it.id == id }?.tweaks ?: LookTweaks()
        edit { it.copy(lookId = id, lookAmount = 1f, tweaks = tweaks) }
    }

    fun setTuning(open: Boolean) = _state.update { it.copy(tuning = open && it.hasLook) }

    /** Lưu bộ lọc đang chỉnh thành bộ lọc mới và chọn nó. */
    fun saveLook(name: String) {
        val state = _state.value
        val base = state.customLook?.base ?: state.edit.lookId?.let(BuiltInLook::find) ?: return
        addLook(CustomLook(library.newId(), name, base, state.edit.tweaks))
        _state.update { it.copy(tuning = false) }
    }

    fun importLook(uri: Uri) {
        viewModelScope.launch {
            val look = try {
                withContext(Dispatchers.IO) {
                    val content = getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                        input.readAtMost(MAX_CUBE_BYTES)
                    }
                    content?.let { library.importCube(files.readName(uri).orEmpty().ifEmpty { "LUT" }.take(MAX_NAME_LENGTH), it) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Cannot import a look", e)
                null
            }
            if (look == null) showMessage(EditorMessage(R.string.look_import_failed)) else addLook(look)
        }
    }

    private fun addLook(look: CustomLook) {
        val looks = _state.value.customLooks + look
        library.save(looks)
        _state.update { it.copy(customLooks = looks, message = EditorMessage(R.string.look_saved, look.name)) }
        selectLook(look.id)
        refreshThumbnails()
    }

    fun deleteLook(look: CustomLook) {
        val looks = _state.value.customLooks - look
        library.save(looks)
        library.deleteFiles(look)
        _state.update { it.copy(customLooks = looks, tuning = false) }
        if (_state.value.edit.lookId == look.id) selectLook(null)
    }

    private fun refreshThumbnails() {
        val photo = photo ?: return
        val geometry = _state.value.edit.geometry
        val custom = _state.value.customLooks
        thumbnailJob?.cancel()
        thumbnailJob = viewModelScope.launch(Dispatchers.Default) {
            val done = mutableMapOf<String, ImageBitmap>()
            fun render(id: String, look: ReadyLook?) {
                val result = EditRenderer.newBitmap(geometry.outputSize(photo.thumbnail.pixelSize))
                PhotoProcessor.render(
                    source = photo.thumbnail,
                    target = result,
                    geometry = geometry,
                    lut = look?.lut,
                    texture = look?.texture ?: LookTexture(),
                )
                done[id] = result.asImageBitmap()
            }
            render(NO_LOOK, null)
            val all = BuiltInLook.entries.map { CustomLook(it.id, "", it) } + custom
            for ((index, look) in all.withIndex()) {
                ensureActive()
                library.prepare(look, look.base, look.tweaks, PhotoProcessor.FAST_LUT)?.let { render(look.id, it) }
                // Đưa lên màn hình từng nhóm, để hàng đầu hiện ra ngay.
                if (index % 8 == 7) _thumbnails.value = done.toMap()
            }
            _thumbnails.value = done.toMap()
        }
    }

    // endregion

    // region Ghép ảnh

    private fun startCollage() {
        val photo = photo ?: return
        val state = _state.value
        viewModelScope.launch {
            val image = withContext(Dispatchers.Default) {
                val source = portraits.apply(photo, photo.preview, state.edit.portrait)
                EditRenderer(getApplication(), library).render(source, state.edit, state.customLook)
            }
            _collage.update { collage -> collage.withCell(0) { it.copy(image = image) } }
        }
    }

    fun changeCollage(transform: (Collage) -> Collage) = _collage.update(transform)

    fun fillCell(index: Int, uri: Uri) {
        viewModelScope.launch {
            try {
                val image = withContext(Dispatchers.Default) { files.open(uri, maxSide = LoadedPhoto.PREVIEW_SIDE) }
                _collage.update { collage -> collage.withCell(index) { CollageCell(image) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Cannot open a collage photo", e)
                showMessage(EditorMessage(R.string.error_open_photo))
            }
        }
    }

    /** Biến ảnh ghép thành ảnh đang chỉnh. */
    fun finishCollage() {
        val collage = _collage.value
        val info = _state.value.edit.info
        load { LoadedPhoto.of(files, collage.toBitmap(COLLAGE_WIDTH), info) }
    }

    // endregion

    // region Dấu

    fun toggleField(field: StampField) = edit { edit ->
        val fields = edit.stamp.fields
        edit.copy(stamp = edit.stamp.copy(fields = if (field in fields) fields - field else fields + field))
    }

    fun changeInfo(transform: (ShotInfo) -> ShotInfo) = change { it.copy(info = transform(it.info)) }

    fun changeStamp(transform: (Stamp) -> Stamp) = change { it.copy(stamp = transform(it.stamp)) }

    /** Điền vị trí hiện tại. Phải có quyền vị trí trước khi gọi. */
    fun useCurrentLocation() {
        viewModelScope.launch {
            val here = location.current()
            if (here == null) {
                showMessage(EditorMessage(R.string.stamp_no_location))
            } else {
                edit {
                    it.copy(
                        info = it.info.copy(latitude = here.latitude, longitude = here.longitude),
                        stamp = it.stamp.copy(fields = it.stamp.fields + StampField.COORDINATES),
                    )
                }
            }
        }
    }

    fun onLocationDenied() = showMessage(EditorMessage(R.string.stamp_location_denied))

    // endregion

    fun save() {
        val photo = photo ?: return
        val state = _state.value
        if (state.saving) return
        val collage = _collage.value.takeIf { state.tab == EditorTab.COLLAGE }
        _state.update { it.copy(saving = true, message = null) }
        viewModelScope.launch {
            val message = try {
                val started = SystemClock.elapsedRealtime()
                val uri = withContext(Dispatchers.Default) {
                    if (collage == null) export(photo, state.edit, state.customLook) else export(collage)
                }
                val millis = SystemClock.elapsedRealtime() - started
                Log.i(TAG, "Saved an edited photo in $millis ms")
                if (collage == null) savedEdit = state.edit else savedCollage = collage
                if (showTimings) {
                    EditorMessage(R.string.photo_saved_timed, millis, uri)
                } else {
                    EditorMessage(R.string.photo_saved, photo = uri)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Cannot save the edited photo", e)
                EditorMessage(R.string.error_save_photo)
            } catch (e: OutOfMemoryError) {
                Log.e(TAG, "Not enough memory to save the photo", e)
                EditorMessage(R.string.error_save_photo)
            }
            _state.update { it.copy(saving = false, message = message) }
        }
    }

    private suspend fun export(photo: LoadedPhoto, edit: Edit, customLook: CustomLook?): Uri {
        // Làm đẹp cần thêm vài bản cùng cỡ trên GPU, nên ảnh phải nhỏ hơn một chút.
        val maxPixels = if (edit.portrait.isOff) PhotoFiles.MAX_PIXELS else PORTRAIT_PIXELS
        return photo.withFullSize(maxPixels) { full ->
            val source = portraits.apply(photo, full, edit.portrait, keep = false)
            val result = EditRenderer(getApplication(), library).render(source, edit, customLook)
            try {
                photo.save(result)
            } finally {
                result.recycle()
                if (source !== full) source.recycle()
            }
        }
    }

    private fun export(collage: Collage): Uri {
        val result = collage.toBitmap(COLLAGE_WIDTH)
        try {
            return files.save(result, original = null)
        } finally {
            result.recycle()
        }
    }

    /** Rời màn hình lúc này thì mất chỉnh sửa hay không. */
    fun hasUnsavedWork(): Boolean {
        if (photo == null) return false
        val collage = _collage.value
        // Ô đầu tự điền bằng ảnh đang chỉnh, nên có thêm ảnh khác mới tính là đang ghép dở.
        val collageStarted = collage.cells.drop(1).any { it.image != null } && collage != savedCollage
        return collageStarted || _state.value.edit != savedEdit
    }

    fun showMessage(message: EditorMessage) = _state.update { it.copy(message = message) }

    override fun onCleared() = studio.close()

    fun dismissMessage() = _state.update { it.copy(message = null) }

    companion object {
        const val NO_LOOK = ""
        const val MAX_NAME_LENGTH = 24
        private const val TAG = "CamX"
        private const val PORTRAIT_PIXELS = 12_000_000
        private const val COLLAGE_WIDTH = 2400

        /** LUT cỡ 65 dạng chữ dài khoảng 8 MB. */
        private const val MAX_CUBE_BYTES = 16 * 1024 * 1024
    }
}

/** Đọc tối đa [limit] byte. `InputStream.readNBytes` chỉ có từ Android 13. */
private fun InputStream.readAtMost(limit: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (output.size() < limit) {
        val count = read(buffer, 0, minOf(buffer.size, limit - output.size()))
        if (count < 0) break
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}
