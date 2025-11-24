package com.example.melodyplayer.utils

import java.util.regex.Pattern

data class LyricLine(
    val startTimeMs: Long,
    val content: String
)

object LrcHelper {
    // Regex linh hoạt hơn:
    // 1. Chấp nhận cả dấu chấm (.) và hai chấm (:) ngăn cách giây và mili giây.
    // 2. Chấp nhận mili giây có 2 hoặc 3 chữ số.
    // Group 1: Phút, Group 2: Giây, Group 3: Mili giây, Group 4: Nội dung
    private val regex = Pattern.compile("\\[(\\d{2}):(\\d{2})[\\.:](\\d{2,3})\\](.*)")

    fun parseLyrics(lrcString: String?): List<LyricLine> {
        if (lrcString.isNullOrBlank()) return emptyList()

        val list = ArrayList<LyricLine>()
        val lines = lrcString.lines() // Tách chuỗi thành từng dòng

        for (line in lines) {
            val matcher = regex.matcher(line)

            // Dùng while để xử lý trường hợp 1 dòng có nhiều timestamp
            // Ví dụ: [00:12.00][00:15.00]Lời bài hát lặp lại
            while (matcher.find()) {
                try {
                    val min = matcher.group(1)?.toLong() ?: 0
                    val sec = matcher.group(2)?.toLong() ?: 0
                    val msStr = matcher.group(3) ?: "00"
                    val content = matcher.group(4)?.trim() ?: ""

                    // Xử lý logic mili giây:
                    // Nếu là 2 số (ví dụ .50) -> là 500ms
                    // Nếu là 3 số (ví dụ .500) -> là 500ms
                    val ms = if (msStr.length == 2) msStr.toLong() * 10 else msStr.toLong()

                    val totalTimeMs = (min * 60 * 1000) + (sec * 1000) + ms

                    // Chỉ thêm vào list nếu nội dung không rỗng
                    // (Hoặc bỏ check này nếu bạn muốn hiển thị dòng trống)
                    if (content.isNotEmpty()) {
                        list.add(LyricLine(totalTimeMs, content))
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
        // Quan trọng: Sắp xếp lại theo thời gian để đảm bảo thứ tự đúng
        return list.sortedBy { it.startTimeMs }
    }
}