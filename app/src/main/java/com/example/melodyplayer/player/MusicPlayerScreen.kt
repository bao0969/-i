package com.example.melodyplayer.player

import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.media3.common.Player
import androidx.navigation.NavController
import androidx.palette.graphics.Palette
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.melodyplayer.model.Song
import com.example.melodyplayer.utils.LyricLine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun MusicPlayerScreen(
    navController: NavController,
    playerVM: PlayerViewModel
) {
    // --- STATE TỪ VIEWMODEL ---
    val currentSong by playerVM.currentSong.collectAsState()
    val isPlaying by playerVM.isPlaying.collectAsState()
    val playlist by playerVM.playlist.collectAsState()
    val position by playerVM.playbackPosition.collectAsState()
    val duration by playerVM.duration.collectAsState()
    val repeatMode by playerVM.repeatMode.collectAsState()
    val favoriteSongs by playerVM.favoriteSongs.collectAsState()
    val sleepEndTime by playerVM.sleepEndTime.collectAsState()

    // Lyric State
    val lyrics by playerVM.lyrics.collectAsState()
    val currentLyricIndex by playerVM.currentLyricIndex.collectAsState()

    // --- UI STATE ---
    var showPlaylist by remember { mutableStateOf(false) }
    var showCollectionDialog by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }

    var sliderValue by remember { mutableFloatStateOf(0f) }
    var isSeeking by remember { mutableStateOf(false) }

    // --- COLORS ---
    var dominantColor by remember { mutableStateOf(Color(0xFF1DB954)) }
    var vibrantColor by remember { mutableStateOf(Color(0xFF1DB954)) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    // --- TRÍCH XUẤT MÀU ---
    LaunchedEffect(currentSong?.imageUrl) {
        currentSong?.imageUrl?.let { url ->
            try {
                val loader = ImageLoader(context)
                val req = ImageRequest.Builder(context).data(url).allowHardware(false).build()
                val result = loader.execute(req) as SuccessResult
                val bmp = (result.drawable as? BitmapDrawable)?.bitmap
                bmp?.let {
                    Palette.from(it).generate { p ->
                        p?.let { palette ->
                            dominantColor = Color(palette.getDominantColor(0xFF1DB954.toInt()))
                            vibrantColor = Color(palette.getVibrantColor(0xFF1DB954.toInt()))
                        }
                    }
                }
            } catch (_: Exception) {}
        }
    }

    val realDuration = duration.coerceAtLeast(1L)
    val progress = if (isSeeking) sliderValue else position.toFloat() / realDuration

    // --- GIAO DIỆN CHÍNH ---
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(dominantColor.copy(0.7f), Color(0xFF0D0D0D))))
    ) {
        Column(
            modifier = Modifier.fillMaxSize().statusBarsPadding()
        ) {
            // 1. TOP BAR
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                Arrangement.SpaceBetween, Alignment.CenterVertically
            ) {
                IconButton(onClick = { navController.popBackStack() }) {
                    Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Color.White, modifier = Modifier.size(32.dp))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("ĐANG PHÁT", color = Color.White.copy(0.7f), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text(if (playlist.isNotEmpty()) "Danh sách phát" else "Riêng lẻ", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                IconButton(onClick = { showSleepDialog = true }) {
                    Icon(Icons.Default.Timer, null, tint = if (sleepEndTime != null) vibrantColor else Color.White)
                }
            }

            // 2. TRÌNH CHIẾU (ẢNH BÌA / LYRIC)
            val pagerState = rememberPagerState(pageCount = { 2 })

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) { page ->
                if (page == 0) {
                    Box(Modifier.fillMaxWidth(), Alignment.Center) {
                        AsyncImage(
                            model = currentSong?.imageUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(320.dp).clip(RoundedCornerShape(12.dp)).shadow(24.dp)
                        )
                    }
                } else {
                    LyricsView(lyrics, currentLyricIndex) { playerVM.seekTo(it) }
                }
            }

            Row(Modifier.height(20.dp).fillMaxWidth(), Arrangement.Center) {
                repeat(2) { i ->
                    Box(Modifier.padding(4.dp).size(6.dp).clip(CircleShape).background(if (pagerState.currentPage == i) Color.White else Color.White.copy(0.3f)))
                }
            }

            // 3. THÔNG TIN & SLIDER
            Column(Modifier.padding(24.dp)) {
                Text(
                    text = currentSong?.title ?: "Chưa chọn bài hát",
                    fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White,
                    modifier = Modifier.fillMaxWidth().basicMarquee(),
                    textAlign = TextAlign.Center
                )
                Text(
                    text = currentSong?.artist ?: "",
                    fontSize = 16.sp, color = Color.White.copy(0.7f),
                    modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
                )

                Spacer(Modifier.height(24.dp))

                Slider(
                    value = progress,
                    onValueChange = { sliderValue = it; isSeeking = true },
                    onValueChangeFinished = { isSeeking = false; playerVM.seekTo((sliderValue * realDuration).toLong()) },
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(0.3f))
                )

                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    val currentPos = if (isSeeking) (sliderValue * realDuration).toLong() else position
                    Text(formatTime(currentPos), color = Color.White.copy(0.7f), fontSize = 12.sp)
                    Text(formatTime(realDuration), color = Color.White.copy(0.7f), fontSize = 12.sp)
                }

                sleepEndTime?.let { end ->
                    val remain = end - System.currentTimeMillis()
                    if (remain > 0) {
                        LaunchedEffect(Unit) { while (true) { delay(1000); sliderValue += 0f } }
                        Text(
                            "Tắt nhạc sau: ${formatTime(remain)}",
                            color = vibrantColor, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp)
                        )
                    }
                }
            }

            // 4. CONTROLS
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                Arrangement.SpaceBetween, Alignment.CenterVertically
            ) {
                val isFav = currentSong?.let { "${it.title}||${it.artist}" in favoriteSongs } == true

                // Nút Tim
                IconButton(onClick = {
                    currentSong?.let {
                        if (isFav) {
                            playerVM.toggleFavorite(it)
                            scope.launch { snackbarHostState.showSnackbar("Đã xóa khỏi Yêu thích") }
                        } else {
                            showCollectionDialog = true
                        }
                    }
                }) {
                    Icon(if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null, tint = if (isFav) vibrantColor else Color.White.copy(0.7f))
                }

                IconButton(onClick = { playerVM.prevSong() }) {
                    Icon(Icons.Default.SkipPrevious, null, tint = Color.White, modifier = Modifier.size(40.dp))
                }

                FloatingActionButton(onClick = { playerVM.togglePlayPause() }, containerColor = Color.White) {
                    Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(36.dp))
                }

                IconButton(onClick = { playerVM.nextSong() }) {
                    Icon(Icons.Default.SkipNext, null, tint = Color.White, modifier = Modifier.size(40.dp))
                }

                IconButton(onClick = { playerVM.cycleRepeatMode() }) {
                    Icon(
                        if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                        null, tint = if (repeatMode != Player.REPEAT_MODE_OFF) vibrantColor else Color.White.copy(0.7f)
                    )
                }
            }

            // 5. BOTTOM ACTIONS
            Row(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 16.dp), Arrangement.SpaceBetween) {
                Icon(Icons.Default.Devices, null, tint = vibrantColor)
                IconButton(onClick = { showPlaylist = !showPlaylist }) {
                    Icon(Icons.Default.QueueMusic, null, tint = Color.White.copy(0.7f))
                }
            }
        }

        // --- DIALOGS ---

        if (showPlaylist) {
            PlaylistOverlay(playlist, currentSong, { showPlaylist = false }) {
                playerVM.playSong(it); showPlaylist = false
            }
        }

        // --- [SỬA LỖI] Dialog Thêm Collection: CHỈ THÊM VÀO COLLECTION ĐƯỢC CHỌN ---
        if (showCollectionDialog) {
            AddToCollectionDialog(
                currentSong = currentSong,
                playerVM = playerVM,
                onDismiss = { showCollectionDialog = false },
                onAddToCollection = { song, colName ->
                    scope.launch {
                        // 1. Thêm vào bộ sưu tập được chọn
                        playerVM.ensureCollectionExists(colName)
                        playerVM.addSongToCollection(song, colName)

                        // 2. Chỉ toggle Favorite nếu người dùng chọn đúng bộ sưu tập "Yêu thích"
                        if (colName == "Yêu thích") {
                            playerVM.toggleFavorite(song)
                        }

                        // 3. Thông báo CHÍNH XÁC tên bộ sưu tập
                        snackbarHostState.showSnackbar("Đã thêm vào $colName")
                    }
                    showCollectionDialog = false
                }
            )
        }

        if (showSleepDialog) {
            SleepTimerDialog(
                onDismiss = { showSleepDialog = false },
                onSelect = { ms ->
                    if (ms == 0L) playerVM.cancelSleepTimer() else playerVM.startSleepTimer(ms)
                    showSleepDialog = false
                    scope.launch { snackbarHostState.showSnackbar(if (ms > 0) "Đã hẹn giờ tắt" else "Đã hủy hẹn giờ") }
                }
            )
        }

        SnackbarHost(hostState = snackbarHostState, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 80.dp))
    }
}

// --- SUB-COMPONENTS ---

@Composable
fun LyricsView(lyrics: List<LyricLine>, currentIndex: Int, onLineClick: (Long) -> Unit) {
    val listState = rememberLazyListState()
    LaunchedEffect(currentIndex) {
        if (currentIndex in lyrics.indices) listState.animateScrollToItem(currentIndex, -150)
    }

    Box(Modifier.fillMaxWidth().height(400.dp).padding(horizontal = 24.dp)) {
        if (lyrics.isEmpty()) {
            Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Đang tải lời bài hát...", color = Color.White.copy(0.5f)) }
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(vertical = 50.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                itemsIndexed(lyrics) { index, line ->
                    val active = index == currentIndex
                    Text(
                        text = line.content,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium,
                            fontSize = if (active) 24.sp else 18.sp
                        ),
                        color = if (active) Color.White else Color.White.copy(0.3f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().clickable { onLineClick(line.startTimeMs) }.animateContentSize()
                    )
                }
            }
        }
    }
}

@Composable
fun PlaylistOverlay(playlist: List<Song>, currentSong: Song?, onClose: () -> Unit, onSelect: (Int) -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(0.7f)).clickable { onClose() }) {
        Column(Modifier.align(Alignment.BottomCenter).fillMaxHeight(0.7f).background(Color(0xFF1E1E1E), RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text("Danh sách phát", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Icon(Icons.Default.Close, null, tint = Color.White, modifier = Modifier.clickable { onClose() })
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 16.dp)) {
                itemsIndexed(playlist) { index, song ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .background(if (song == currentSong) Color(0xFF333333) else Color.Transparent)
                            .clickable { onSelect(index) }.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(song.imageUrl, null, Modifier.size(50.dp).clip(RoundedCornerShape(4.dp)), contentScale = ContentScale.Crop)
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            Text(song.title, color = if (song == currentSong) Color(0xFF1DB954) else Color.White, maxLines = 1)
                            Text(song.artist, color = Color.Gray, fontSize = 12.sp, maxLines = 1)
                        }
                        if (song == currentSong) Icon(Icons.Default.Equalizer, null, tint = Color(0xFF1DB954))
                    }
                }
            }
        }
    }
}

@Composable
fun AddToCollectionDialog(
    currentSong: Song?, playerVM: PlayerViewModel, onDismiss: () -> Unit, onAddToCollection: (Song, String) -> Unit
) {
    val collections by playerVM.collections.collectAsState()
    var selectedCollection by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Color(0xFF282828),
        title = { Text("Thêm vào bộ sưu tập", color = Color.White) },
        text = {
            LazyColumn(Modifier.heightIn(max = 300.dp)) {
                if (collections.isEmpty()) item { Text("Chưa có bộ sưu tập nào.", color = Color.Gray) }
                items(collections) { col ->
                    Row(Modifier.fillMaxWidth().clickable { selectedCollection = col }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = selectedCollection == col, onClick = { selectedCollection = col }, colors = RadioButtonDefaults.colors(selectedColor = Color(0xFF1DB954)))
                        Text(col, color = Color.White, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (currentSong != null && selectedCollection != null) onAddToCollection(currentSong!!, selectedCollection!!) },
                enabled = selectedCollection != null,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1DB954))
            ) { Text("Thêm", color = Color.White) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy", color = Color.Gray) } }
    )
}

@Composable
fun SleepTimerDialog(onDismiss: () -> Unit, onSelect: (Long) -> Unit) {
    var selectedTab by remember { mutableStateOf(0) }

    // Biến cho Tab 1: Hẹn giờ theo giờ đồng hồ
    var alarmHour by remember { mutableIntStateOf(0) }
    var alarmMinute by remember { mutableIntStateOf(0) }

    // Biến mới cho Tab 0: Hẹn giờ theo thời lượng (Giờ - Phút - Giây)
    var durationHour by remember { mutableIntStateOf(0) }
    var durationMinute by remember { mutableIntStateOf(0) }
    var durationSecond by remember { mutableIntStateOf(0) } // Thêm biến giây

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1E1E1E),
        title = { Text("Hẹn giờ tắt nhạc", color = Color.White) },
        text = {
            Column {
                // --- TAB HEADER ---
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFF2C2C2C), RoundedCornerShape(8.dp))
                ) {
                    listOf("Nhanh", "Theo giờ").forEachIndexed { index, title ->
                        Box(
                            Modifier.weight(1f).clickable { selectedTab = index }
                                .background(
                                    if (selectedTab == index) Color(0xFF1DB954) else Color.Transparent,
                                    RoundedCornerShape(8.dp)
                                ).padding(vertical = 12.dp),
                            Alignment.Center
                        ) {
                            Text(title, color = Color.White, fontSize = 13.sp)
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))

                // --- TAB CONTENT ---
                if (selectedTab == 0) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        // Các mốc có sẵn
                        listOf(5, 10, 20, 30, 60).forEach { m ->
                            Text("$m phút", color = Color.White, modifier = Modifier.fillMaxWidth().clickable { onSelect(m * 60000L) }.padding(12.dp))
                        }
                        Text("Hủy hẹn giờ", color = Color.Red, modifier = Modifier.fillMaxWidth().clickable { onSelect(0L) }.padding(12.dp))

                        HorizontalDivider(color = Color.Gray, thickness = 0.5.dp, modifier = Modifier.padding(vertical = 8.dp))

                        // --- PHẦN TÙY CHỈNH: GIỜ : PHÚT : GIÂY ---
                        Text("Tùy chỉnh (Giờ : Phút : Giây)", color = Color.LightGray, fontSize = 14.sp, modifier = Modifier.padding(bottom = 8.dp))

                        Row(
                            Modifier.fillMaxWidth(),
                            Arrangement.Center,
                            Alignment.CenterVertically
                        ) {
                            // Giờ
                            NumberPicker(durationHour, 23) { durationHour = it }
                            Text(" : ", color = Color.White, fontSize = 20.sp, modifier = Modifier.padding(horizontal = 4.dp))

                            // Phút
                            NumberPicker(durationMinute, 59) { durationMinute = it }
                            Text(" : ", color = Color.White, fontSize = 20.sp, modifier = Modifier.padding(horizontal = 4.dp))

                            // Giây (Mới thêm)
                            NumberPicker(durationSecond, 59) { durationSecond = it }
                        }

                        Button(
                            onClick = {
                                // Tính tổng mili-giây: (Giờ*3600000) + (Phút*60000) + (Giây*1000)
                                val totalMillis = (durationHour * 3600000L) + (durationMinute * 60000L) + (durationSecond * 1000L)
                                if (totalMillis > 0) {
                                    onSelect(totalMillis)
                                }
                            },
                            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3E3E3E))
                        ) { Text("Bắt đầu đếm ngược") }
                    }

                } else {
                    // === TAB 1: GIỮ NGUYÊN ===
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Tắt nhạc lúc:", color = Color.LightGray, modifier = Modifier.padding(bottom = 16.dp))
                        Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
                            NumberPicker(alarmHour, 23) { alarmHour = it }
                            Text(":", color = Color.White, fontSize = 24.sp, modifier = Modifier.padding(horizontal = 8.dp))
                            NumberPicker(alarmMinute, 59) { alarmMinute = it }
                        }
                        Button(
                            onClick = {
                                val cal = Calendar.getInstance()
                                val now = cal.timeInMillis
                                cal.set(Calendar.HOUR_OF_DAY, alarmHour)
                                cal.set(Calendar.MINUTE, alarmMinute)
                                cal.set(Calendar.SECOND, 0)
                                if (cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_YEAR, 1)
                                onSelect(cal.timeInMillis - now)
                            },
                            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1DB954))
                        ) { Text("Đặt giờ") }
                    }
                }
            }
        },
        confirmButton = {}
    )
}

@Composable
fun NumberPicker(value: Int, max: Int, onValueChange: (Int) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = { onValueChange((value + 1) % (max + 1)) }) { Icon(Icons.Default.KeyboardArrowUp, null, tint = Color.White) }
        Text(String.format("%02d", value), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        IconButton(onClick = { onValueChange(if (value > 0) value - 1 else max) }) { Icon(Icons.Default.KeyboardArrowDown, null, tint = Color.White) }
    }
}

fun formatTime(ms: Long): String {
    val s = ms / 1000
    return String.format("%02d:%02d", s / 60, s % 60)
}