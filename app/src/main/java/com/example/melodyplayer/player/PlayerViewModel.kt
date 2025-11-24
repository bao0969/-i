@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.example.melodyplayer.player

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.melodyplayer.model.Song
import com.example.melodyplayer.player.service.PlaybackService
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.guava.await
import java.io.File
import java.io.InputStreamReader
import java.net.URL
import kotlin.math.max

// --- IMPORT HELPER CỦA BẠN ---
// (Đảm bảo bạn vẫn giữ file LrcHelper và LyricLine trong project)
import com.example.melodyplayer.utils.LrcHelper
import com.example.melodyplayer.utils.LyricLine

@OptIn(UnstableApi::class)
class PlayerViewModel(app: Application) : AndroidViewModel(app) {

    private val TAG = "PlayerViewModel"
    private val context = app.applicationContext
    private val controllerFuture: ListenableFuture<MediaController>
    private var controller: MediaController? = null
    private var positionJob: Job? = null

    private val mediaIdToSong = mutableMapOf<String, Song>()

    // --- DATA STORE CHO TRẠNG THÁI TIM ---
    private val favoritesDataStore = FavoritesDataStore(context)
    private val _favoriteSongs = MutableStateFlow<Set<String>>(emptySet())
    val favoriteSongs: StateFlow<Set<String>> = _favoriteSongs.asStateFlow()

    // --- SHARED PREFS CHO BỘ SƯU TẬP ---
    private val collectionsPrefs = context.getSharedPreferences("collections", Context.MODE_PRIVATE)
    private val _collections = MutableStateFlow<List<String>>(emptyList())
    val collections: StateFlow<List<String>> = _collections.asStateFlow()

    // ================== LYRICS STATE ==================
    private val _lyrics = MutableStateFlow<List<LyricLine>>(emptyList())
    val lyrics: StateFlow<List<LyricLine>> = _lyrics.asStateFlow()

    private val _currentLyricIndex = MutableStateFlow(-1)
    val currentLyricIndex: StateFlow<Int> = _currentLyricIndex.asStateFlow()

    // Thêm Offset để chỉnh tay nếu cần (tùy chọn)
    private val _lyricOffset = MutableStateFlow(0L)

    init {
        // Khởi tạo MediaController
        val sessionToken = SessionToken(
            context,
            ComponentName(context, PlaybackService::class.java)
        )
        controllerFuture = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture.addListener(
            {
                try {
                    val controllerInstance = controllerFuture.get()
                    setupController(controllerInstance)
                } catch (e: Exception) {
                    Log.e(TAG, "Không thể khởi tạo MediaController", e)
                    _playbackError.value = "Không thể kết nối đến trình phát"
                }
            },
            ContextCompat.getMainExecutor(context)
        )

        // Lắng nghe thay đổi của danh sách yêu thích
        viewModelScope.launch {
            favoritesDataStore.favoriteSongs.collect {
                _favoriteSongs.value = it
            }
        }

        reloadCollections()
    }

    // ================== QUẢN LÝ COLLECTIONS ==================

    private fun reloadCollections() {
        val allKeys = collectionsPrefs.all.keys
        _collections.value = allKeys
            .filter { it.startsWith("collection_") }
            .map { it.removePrefix("collection_") }
            .sorted()
    }

    suspend fun ensureCollectionExists(collectionName: String) {
        withContext(Dispatchers.IO) {
            val key = "collection_$collectionName"
            if (!collectionsPrefs.contains(key)) {
                collectionsPrefs.edit().putStringSet(key, mutableSetOf()).commit()
                withContext(Dispatchers.Main) {
                    reloadCollections()
                }
            }
        }
    }

    suspend fun addSongToCollection(song: Song, collectionName: String) {
        withContext(Dispatchers.IO) {
            ensureCollectionExists(collectionName)
            val key = "collection_$collectionName"
            val currentSongs = collectionsPrefs.getStringSet(key, mutableSetOf())?.toMutableSet() ?: mutableSetOf()

            val songKey = "${song.title}||${song.artist}||${song.imageUrl ?: ""}||${song.audioUrl ?: ""}||${song.resId ?: ""}"

            currentSongs.add(songKey)
            collectionsPrefs.edit().putStringSet(key, currentSongs).commit()

            withContext(Dispatchers.Main) {
                reloadCollections()
            }
        }
    }

    fun getSongsInCollection(collectionName: String): List<Song> {
        val key = "collection_$collectionName"
        val songsSet = collectionsPrefs.getStringSet(key, emptySet()) ?: emptySet()
        return songsSet.mapNotNull { songString ->
            val parts = songString.split("||")
            if (parts.size >= 2) {
                Song(
                    title = parts[0],
                    artist = parts[1],
                    imageUrl = parts.getOrNull(2)?.takeIf { it.isNotBlank() },
                    audioUrl = parts.getOrNull(3)?.takeIf { it.isNotBlank() },
                    resId = parts.getOrNull(4)?.takeIf { it.isNotBlank() }
                )
            } else null
        }
    }

    suspend fun removeSongFromCollection(song: Song, collectionName: String) {
        withContext(Dispatchers.IO) {
            val key = "collection_$collectionName"
            val currentSongs = collectionsPrefs.getStringSet(key, mutableSetOf())?.toMutableSet() ?: return@withContext

            currentSongs.removeIf { it.startsWith("${song.title}||${song.artist}") }

            collectionsPrefs.edit().putStringSet(key, currentSongs).commit()
            withContext(Dispatchers.Main) {
                reloadCollections()
            }
        }
    }

    suspend fun deleteCollection(collectionName: String) {
        withContext(Dispatchers.IO) {
            val key = "collection_$collectionName"
            collectionsPrefs.edit().remove(key).commit()
            Log.d(TAG, "Đã xóa bộ sưu tập: $collectionName")
            withContext(Dispatchers.Main) {
                reloadCollections()
            }
        }
    }

    // ================== QUẢN LÝ YÊU THÍCH ==================

    fun toggleFavorite(song: Song) {
        viewModelScope.launch {
            val songKey = "${song.title}||${song.artist}"
            val currentFavorites = _favoriteSongs.value

            if (currentFavorites.contains(songKey)) {
                favoritesDataStore.removeFavorite(song)
                removeSongFromCollection(song, "Yêu thích")
            } else {
                favoritesDataStore.addFavorite(song)
                addSongToCollection(song, "Yêu thích")
            }
        }
    }

    // ================== QUẢN LÝ DANH SÁCH CHỌN TẠM ==================

    private val _selectedCollectionSongs = MutableStateFlow<List<Song>>(emptyList())
    val selectedCollectionSongs: StateFlow<List<Song>> = _selectedCollectionSongs.asStateFlow()

    fun setSelectedCollectionSongs(songs: List<Song>) {
        _selectedCollectionSongs.value = songs
    }

    // ================== PLAYER LOGIC ==================

    private val _playlist = MutableStateFlow<List<Song>>(emptyList())
    val playlist: StateFlow<List<Song>> = _playlist.asStateFlow()

    private val _currentSong = MutableStateFlow<Song?>(null)
    val currentSong: StateFlow<Song?> = _currentSong.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _playbackPosition = MutableStateFlow(0L)
    val playbackPosition: StateFlow<Long> = _playbackPosition.asStateFlow()

    private val _duration = MutableStateFlow(0L)
    val duration: StateFlow<Long> = _duration.asStateFlow()

    private val _bufferedPosition = MutableStateFlow(0L)
    val bufferedPosition: StateFlow<Long> = _bufferedPosition.asStateFlow()

    private val _shuffleEnabled = MutableStateFlow(false)
    val shuffleEnabled: StateFlow<Boolean> = _shuffleEnabled.asStateFlow()

    private val _repeatMode = MutableStateFlow(Player.REPEAT_MODE_OFF)
    val repeatMode: StateFlow<Int> = _repeatMode.asStateFlow()

    private val _playbackError = MutableStateFlow<String?>(null)
    val playbackError: StateFlow<String?> = _playbackError.asStateFlow()

    fun clearError() {
        _playbackError.value = null
    }

    // ================== LYRIC LOGIC (MỚI - KHÔNG DÙNG API) ==================

    /**
     * Hàm này tự động tải lyric dựa trên nguồn nhạc:
     * 1. Nếu là URL Online -> Đổi đuôi thành .lrc và tải về.
     * 2. Nếu là File Local -> Tìm file .lrc cùng thư mục.
     * 3. Nếu là Resource ID -> Tìm file .lrc trong assets.
     */
    // ================== LYRIC LOGIC (CẬP NHẬT) ==================

    private fun loadLyrics(song: Song) {
        viewModelScope.launch(Dispatchers.IO) {
            // 1. Reset trạng thái cũ
            _lyrics.value = emptyList()
            _currentLyricIndex.value = -1

            var lyricContent: String? = null

            try {
                // --- ƯU TIÊN 1: Lấy trực tiếp từ trường 'lyrics' trong Model Song ---
                // (Đây là chỗ chứa link file .lrc trên Cloudinary mà bạn đã khai báo)
                if (!song.lyrics.isNullOrBlank() && song.lyrics.startsWith("http")) {
                    Log.d(TAG, "🔗 Đang tải lyric từ link được chỉ định: ${song.lyrics}")
                    try {
                        lyricContent = URL(song.lyrics).readText()
                    } catch (e: Exception) {
                        Log.w(TAG, "❌ Link lyric chỉ định bị lỗi, thử fallback sang nguồn khác...")
                    }
                }

                // --- ƯU TIÊN 2: Nếu không có link riêng, thử tìm trong Assets (Nhạc Offline) ---
                if (lyricContent == null && !song.resId.isNullOrBlank()) {
                    val fileName = "${song.resId}.lrc"
                    try {
                        lyricContent = context.assets.open(fileName).use {
                            InputStreamReader(it).readText()
                        }
                    } catch (_: Exception) {}
                }

                // --- ƯU TIÊN 3: Tự đoán link từ Audio URL (Fallback cuối cùng) ---
                if (lyricContent == null && !song.audioUrl.isNullOrBlank()) {
                    val url = song.audioUrl
                    if (url.startsWith("http")) {
                        // Xử lý Cloudinary: Đổi đuôi .mp3 -> .lrc và folder /video/ -> /raw/
                        var lrcUrl = if (url.contains(".")) url.substringBeforeLast(".") + ".lrc" else "$url.lrc"
                        if (lrcUrl.contains("/video/upload/")) {
                            lrcUrl = lrcUrl.replace("/video/upload/", "/raw/upload/")
                        }

                        try {
                            lyricContent = URL(lrcUrl).readText()
                        } catch (e: Exception) {
                            Log.e(TAG, "Không tìm thấy lyric tự động: ${e.message}")
                        }
                    }
                }

                // 2. Parse và đẩy lên UI
                if (!lyricContent.isNullOrBlank()) {
                    val parsedLyrics = LrcHelper.parseLyrics(lyricContent)
                    withContext(Dispatchers.Main) {
                        if (parsedLyrics.isNotEmpty()) {
                            _lyrics.value = parsedLyrics
                            Log.d(TAG, "✅ Đã load xong ${parsedLyrics.size} dòng lyric")
                        }
                    }
                } else {
                    Log.d(TAG, "⚠️ Không tìm thấy nội dung lyric nào cho bài: ${song.title}")
                }

            } catch (e: Exception) {
                Log.e(TAG, "🔥 Lỗi tải lyric: ${e.message}")
            }
        }
    }
    // ================== PLAYLIST & CONTROLLER LOGIC ==================

    fun setPlaylist(songs: List<Song>, startIndex: Int = 0) {
        if (songs.isEmpty()) {
            _playbackError.value = "Danh sách phát trống"
            return
        }

        viewModelScope.launch {
            val controller = awaitController() ?: return@launch
            ensureServiceRunning()

            val targetSong = songs.getOrNull(startIndex)

            try {
                val mediaItems = buildMediaItems(songs)
                if (mediaItems.isEmpty()) {
                    _playbackError.value = "Không có bài hát hợp lệ."
                    return@launch
                }

                var newIndex = 0
                if (targetSong != null) {
                    newIndex = mediaItems.indexOfFirst {
                        it.mediaMetadata.title == targetSong.title &&
                                it.mediaMetadata.artist == targetSong.artist
                    }
                }
                if (newIndex == -1) newIndex = 0

                controller.setMediaItems(mediaItems, newIndex, 0L)
                controller.prepare()
                controller.play()

                _playlist.value = songs
                _playbackError.value = null
            } catch (e: Exception) {
                Log.e(TAG, "Lỗi setup playlist: ${e.message}", e)
                _playbackError.value = "Lỗi: ${e.message}"
            }
        }
    }

    fun playSong(index: Int) {
        val songs = _playlist.value
        if (songs.isEmpty() || index !in songs.indices) return

        viewModelScope.launch {
            val controller = awaitController() ?: return@launch
            ensureServiceRunning()
            try {
                val targetSong = songs[index]
                var foundIndex = -1

                for (i in 0 until controller.mediaItemCount) {
                    val item = controller.getMediaItemAt(i)
                    if (item.mediaMetadata.title == targetSong.title &&
                        item.mediaMetadata.artist == targetSong.artist) {
                        foundIndex = i
                        break
                    }
                }

                if (foundIndex != -1) {
                    controller.seekTo(foundIndex, 0L)
                    controller.play()
                } else {
                    _playbackError.value = "Không tìm thấy bài hát"
                }
            } catch (e: Exception) {
                Log.e(TAG, "Lỗi chuyển bài", e)
            }
        }
    }

    fun togglePlayPause() {
        controller?.let {
            if (it.isPlaying) it.pause() else it.play()
        }
    }

    fun nextSong() {
        controller?.let { if (it.hasNextMediaItem()) it.seekToNextMediaItem() }
    }

    fun prevSong() {
        controller?.let { if (it.hasPreviousMediaItem()) it.seekToPreviousMediaItem() }
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs)
    }

    fun toggleShuffle() {
        controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    }

    fun cycleRepeatMode() {
        controller?.let {
            val newMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            it.repeatMode = newMode
        }
    }

    private suspend fun awaitController(): MediaController? {
        controller?.let { return it }
        return try {
            val controllerInstance = controllerFuture.await()
            if (controller == null) setupController(controllerInstance)
            controllerInstance
        } catch (e: Exception) {
            _playbackError.value = "Không thể kết nối đến trình phát"
            null
        }
    }

    private fun setupController(controllerInstance: MediaController) {
        controller = controllerInstance
        _isPlaying.value = controllerInstance.isPlaying
        _shuffleEnabled.value = controllerInstance.shuffleModeEnabled
        _repeatMode.value = controllerInstance.repeatMode

        controllerInstance.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _isPlaying.value = isPlaying
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // 1. Cập nhật bài hát hiện tại
                val song = mediaItem?.mediaId?.let { mediaIdToSong[it] }
                _currentSong.value = song

                // Reset Offset
                _lyricOffset.value = 0L

                // 2. Tải Lyric mới (GỌI HÀM loadLyrics THAY VÌ API)
                if (song != null) {
                    loadLyrics(song)
                } else {
                    _lyrics.value = emptyList()
                    _currentLyricIndex.value = -1
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                handlePlaybackError(error)
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                _shuffleEnabled.value = shuffleModeEnabled
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                _repeatMode.value = repeatMode
            }
        })

        // 3. Vòng lặp cập nhật tiến độ và highlight lyric
        positionJob?.cancel()
        positionJob = viewModelScope.launch {
            while (isActive) {
                val duration = controllerInstance.duration
                val buffered = controllerInstance.bufferedPosition
                val currentPos = max(0L, controllerInstance.currentPosition)

                _playbackPosition.value = currentPos
                _duration.value = if (duration != C.TIME_UNSET && duration > 0) duration else 0L
                _bufferedPosition.value = if (buffered != C.TIME_UNSET && buffered > 0) buffered else 0L

                // Logic Highlight Lyric
                val lyricsList = _lyrics.value
                val offset = _lyricOffset.value

                if (lyricsList.isNotEmpty()) {
                    val adjustedPos = currentPos - offset
                    val index = lyricsList.indexOfLast { it.startTimeMs <= adjustedPos }
                    if (index != _currentLyricIndex.value) {
                        _currentLyricIndex.value = index
                    }
                }

                delay(100) // 100ms cho mượt
            }
        }
    }

    private fun handlePlaybackError(error: PlaybackException) {
        Log.e(TAG, "Lỗi phát nhạc: ${error.message}", error)
        _playbackError.value = error.localizedMessage ?: "Đã xảy ra lỗi"
    }

    private fun ensureServiceRunning() {
        try {
            val intent = Intent(context, PlaybackService::class.java)
            ContextCompat.startForegroundService(context, intent)
        } catch (e: Exception) {
            Log.w(TAG, "Không thể khởi chạy service", e)
        }
    }

    private fun buildMediaItems(songs: List<Song>): List<MediaItem> {
        mediaIdToSong.clear()
        return songs.mapIndexedNotNull { index, song ->
            var finalUri: Uri? = null
            if (!song.resId.isNullOrBlank()) {
                val resourceId = context.resources.getIdentifier(song.resId, "raw", context.packageName)
                if (resourceId != 0) finalUri = Uri.parse("android.resource://${context.packageName}/$resourceId")
            }
            val cleanUrl = song.audioUrl?.trim() ?: ""
            if (finalUri == null && cleanUrl.startsWith("http")) finalUri = Uri.parse(cleanUrl)

            if (finalUri == null) return@mapIndexedNotNull null

            val mediaId = "item-$index-${song.title.hashCode()}"
            val metadata = MediaMetadata.Builder()
                .setTitle(song.title.ifBlank { "Unknow" })
                .setArtist(song.artist.ifBlank { "Unknown" })
                .setArtworkUri(song.imageUrl?.let { Uri.parse(it) })
                .build()

            val mediaItem = MediaItem.Builder()
                .setMediaId(mediaId)
                .setUri(finalUri)
                .setMediaMetadata(metadata)
                .build()

            mediaIdToSong[mediaId] = song
            mediaItem
        }
    }

    // ======================= SLEEP TIMER ==========================
    private var sleepJob: Job? = null
    private val _sleepEndTime = MutableStateFlow<Long?>(null)
    val sleepEndTime: StateFlow<Long?> = _sleepEndTime.asStateFlow()

    fun startSleepTimer(durationMillis: Long) {
        sleepJob?.cancel()
        val endTime = System.currentTimeMillis() + durationMillis
        _sleepEndTime.value = endTime

        sleepJob = viewModelScope.launch {
            delay(durationMillis)
            controller?.pause()
            _sleepEndTime.value = null
        }
    }

    fun cancelSleepTimer() {
        sleepJob?.cancel()
        _sleepEndTime.value = null
    }

    override fun onCleared() {
        super.onCleared()
        positionJob?.cancel()
        sleepJob?.cancel()
        controller?.release()
        controller = null
        controllerFuture.cancel(true)
    }
}