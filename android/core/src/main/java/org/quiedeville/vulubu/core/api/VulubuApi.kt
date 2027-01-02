package org.quiedeville.vulubu.core.api

import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.HTTP
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

/** The vulubu REST API; paths are relative to `BuildConfig.API_BASE_URL`. */
interface VulubuApi {
    @POST("auth/register/")
    suspend fun register(@Body body: RegisterRequest): Me

    @POST("auth/token/")
    suspend fun login(@Body body: LoginRequest): TokenPair

    @POST("auth/google/")
    suspend fun googleSignIn(@Body body: GoogleSignInRequest): GoogleTokens

    @POST("auth/logout/")
    suspend fun logout(@Body body: RefreshRequest): Response<Unit>

    @POST("auth/password/reset/")
    suspend fun resetPassword(@Body body: EmailRequest): Response<Unit>

    @POST("auth/verify-email/resend/")
    suspend fun resendVerification(@Body body: EmailRequest): Response<Unit>

    @GET("me/")
    suspend fun me(): Me

    @GET("works/lookup/")
    suspend fun lookup(
        @Query("type") type: String,
        @Query("q") query: String? = null,
        @Query("author") author: String? = null,
        @Query("isbn") isbn: String? = null,
        /** Issue #17: a video's URL, or a shared text that contains it. */
        @Query("url") url: String? = null,
        /** OEU-14: the town of a show, required with its title. */
        @Query("city") city: String? = null
    ): LookupResult

    @POST("works/")
    suspend fun createExternalWork(@Body body: ExternalWorkRequest): WorkDto

    @POST("works/")
    suspend fun createManualWork(@Body body: ManualWorkRequest): WorkDto

    @GET("works/{id}/")
    suspend fun work(@Path("id") id: String): WorkDto

    /** Issue #39: fill the missing publisher or collection of a book in my list. */
    @PATCH("works/{id}/")
    suspend fun fillBookDetails(@Path("id") id: String, @Body body: BookDetailsFill): WorkDto

    /** OEU-16: names typed before for a role (`playwright`, `director`, `cast`, `performer`,
     * `opening_act`, `company`); `q` of 2 characters at least. */
    @GET("names/suggest/")
    suspend fun suggestNames(
        @Query("role") role: String,
        @Query("q") query: String
    ): List<NameSuggestionDto>

    /** OEU-17: known venues whose name looks like `q` (2 characters at least), in a town if given. */
    @GET("venues/")
    suspend fun searchVenues(
        @Query("q") query: String,
        @Query("city") city: String? = null
    ): List<VenueDto>

    /** OEU-17: the known venue at a DATAtourisme address (same town, 100 m at most); 204 if none. */
    @GET("venues/nearby/")
    suspend fun nearbyVenue(
        @Query("insee") insee: String,
        @Query("lat") latitude: Double,
        @Query("lon") longitude: Double
    ): Response<VenueDto>

    /** Issue #78: a venue created offline; sent again, the server returns the same venue. */
    @POST("venues/")
    suspend fun createVenue(@Body body: VenueWrite): VenueDto

    /** Issue #78: a performance added offline to a show already on the server (idempotent on its id). */
    @POST("works/{id}/performances/")
    suspend fun addPerformance(
        @Path("id") workId: String,
        @Body body: PerformanceWrite
    ): PerformanceDto

    /** OEU-18: fill the empty credits, company or URL of a show in my list. */
    @PATCH("works/{id}/")
    suspend fun fillShowDetails(@Path("id") id: String, @Body body: ShowDetailsFill): WorkDto

    @GET("entries/")
    suspend fun syncEntries(
        @Query("since") since: String? = null,
        @Query("after") after: String? = null
    ): SyncPage

    @PUT("entries/{id}/")
    suspend fun putEntry(@Path("id") id: String, @Body body: EntryWrite): EntryDto

    @DELETE("entries/{id}/")
    suspend fun deleteEntry(@Path("id") id: String): Response<Unit>

    @GET("app/version/")
    suspend fun appVersion(): AppVersion

    @PATCH("me/")
    suspend fun updateMe(@Body body: MePatch): Me

    /** CPT-6: the password is asked again. */
    @HTTP(method = "DELETE", path = "me/", hasBody = true)
    suspend fun deleteAccount(@Body body: DeleteAccountRequest): Response<Unit>

    @Streaming
    @GET("me/export/")
    suspend fun export(): ResponseBody

    @GET("me/following/")
    suspend fun following(): List<UserSummary>

    @GET("me/followers/")
    suspend fun followers(): List<UserSummary>

    @GET("feed/")
    suspend fun feed(
        @Query("type") type: String? = null,
        @Query("cursor") cursor: String? = null
    ): SharedEntryPage

    /** SOC-5: community rankings of one type; period month|year|all, by objective|personal|count. */
    @GET("rankings/")
    suspend fun rankings(
        @Query("type") type: String,
        @Query("period") period: String,
        @Query("by") by: String
    ): List<RankingRow>

    /** One entry I may read, as on the lists (404 when it is hidden from me). */
    @GET("shared-entries/{id}/")
    suspend fun sharedEntry(@Path("id") id: String): SharedEntryDto

    /** SOC-11: my friends; SOC-10: `work` marks who already has it pending from me. */
    @GET("me/friends/")
    suspend fun friends(@Query("work") work: String? = null): List<FriendDto>

    /** Issue #170: the books my friends lent me, the current ones first. */
    @GET("me/borrowed/")
    suspend fun borrowed(): List<BorrowedLoanDto>

    @POST("recommendations/")
    suspend fun recommend(@Body body: RecommendRequest): RecommendResult

    /** SOC-12: a new public link to the work of one of my entries (issue #126). */
    @POST("entries/{id}/share/")
    suspend fun shareEntry(@Path("id") id: String): ShareLinkDto

    @GET("recommendations/")
    suspend fun recommendations(): List<RecommendationDto>

    @GET("recommendations/count/")
    suspend fun recommendationCount(): RecommendationCount

    /** When the work is already in my list; otherwise saving an entry accepts it. */
    @POST("recommendations/{id}/accept/")
    suspend fun acceptRecommendation(@Path("id") id: Long): Response<Unit>

    @POST("recommendations/{id}/decline/")
    suspend fun declineRecommendation(@Path("id") id: Long): Response<Unit>

    @GET("works/{id}/entries/")
    suspend fun workEntries(
        @Path("id") id: String,
        @Query("cursor") cursor: String? = null
    ): SharedEntryPage

    /** Issue #139: the latest viewing of each person I may see. */
    @GET("works/{id}/viewings/")
    suspend fun workViewings(@Path("id") id: String): List<ViewingDto>

    /** Issue #139: create or replace one of my viewings, idempotent on its id. */
    @PUT("viewings/{id}/")
    suspend fun putViewing(@Path("id") id: String, @Body body: ViewingWrite): MyViewingDto

    @DELETE("viewings/{id}/")
    suspend fun deleteViewing(@Path("id") id: String): Response<Unit>

    @GET("users/")
    suspend fun searchUsers(@Query("q") query: String): List<UserSummary>

    @GET("users/{pseudo}/")
    suspend fun user(@Path("pseudo") pseudo: String): PublicProfile

    @GET("users/{pseudo}/entries/")
    suspend fun userEntries(
        @Path("pseudo") pseudo: String,
        @Query("type") type: String? = null,
        @Query("cursor") cursor: String? = null
    ): SharedEntryPage

    @POST("users/{pseudo}/follow/")
    suspend fun follow(@Path("pseudo") pseudo: String): Response<Unit>

    @DELETE("users/{pseudo}/follow/")
    suspend fun unfollow(@Path("pseudo") pseudo: String): Response<Unit>

    @POST("users/{pseudo}/block/")
    suspend fun block(@Path("pseudo") pseudo: String): Response<Unit>

    @DELETE("users/{pseudo}/block/")
    suspend fun unblock(@Path("pseudo") pseudo: String): Response<Unit>

    @GET("me/blocked/")
    suspend fun blocked(): List<UserSummary>

    /** SOC-11: ask to be friends (or accept their request); `too_soon` within 30 days of a no. */
    @POST("users/{pseudo}/friend/")
    suspend fun askFriend(@Path("pseudo") pseudo: String): FriendState

    /** SOC-11: end the friendship, or cancel my pending request (the follows stay). */
    @DELETE("users/{pseudo}/friend/")
    suspend fun unfriend(@Path("pseudo") pseudo: String): Response<Unit>

    /**
     * SOC-11: cancel my pending request only, never a friendship accepted meanwhile; the state is
     * `none`, or `friends` when they accepted before the cancel.
     */
    @DELETE("users/{pseudo}/friend/")
    suspend fun cancelFriendRequest(
        @Path("pseudo") pseudo: String,
        @Query("cancel") cancel: String = "request"
    ): FriendState

    @GET("me/friend-requests/")
    suspend fun friendRequests(): List<FriendRequestDto>

    @GET("me/friend-requests/count/")
    suspend fun friendRequestCount(): FriendRequestCount

    @POST("friend-requests/{id}/accept/")
    suspend fun acceptFriendRequest(@Path("id") id: Long): Response<Unit>

    @POST("friend-requests/{id}/decline/")
    suspend fun declineFriendRequest(@Path("id") id: Long): Response<Unit>

    @POST("reports/")
    suspend fun report(@Body body: ReportRequest): Response<Unit>

    @GET("admin/stats/")
    suspend fun adminStats(@Query("period") period: String): AdminStats

    @GET("admin/artwork/")
    suspend fun adminArtwork(
        @Query("type") type: String? = null,
        @Query("status") status: String? = null
    ): List<MissingArtwork>

    @POST("admin/artwork/{workId}/retry/")
    suspend fun retryArtwork(@Path("workId") workId: String): Response<Unit>
}
