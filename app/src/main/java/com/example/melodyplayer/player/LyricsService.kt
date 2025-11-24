package com.example.melodyplayer.network

import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query

// Model giữ nguyên
data class LrcLibResponse(
    val id: Int,
    val name: String?,
    val artistName: String?,
    val duration: Double?,
    val syncedLyrics: String?
)

interface LrcLibApi {
    // API cũ (giữ lại nếu muốn, nhưng ta sẽ không dùng nữa)
    @GET("/api/get")
    suspend fun getLyrics(
        @Query("track_name") trackName: String,
        @Query("artist_name") artistName: String,
        @Query("duration") duration: Int
    ): LrcLibResponse

    // [MỚI] API Tìm kiếm (Linh hoạt hơn nhiều)
    @GET("/api/search")
    suspend fun searchLyrics(
        @Query("q") query: String
    ): List<LrcLibResponse> // Trả về danh sách kết quả
}

object RetrofitClient {
    private const val BASE_URL = "https://lrclib.net"

    val instance: LrcLibApi by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(LrcLibApi::class.java)
    }
}