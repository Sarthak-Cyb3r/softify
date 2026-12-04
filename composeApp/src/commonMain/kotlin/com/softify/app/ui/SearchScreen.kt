package com.softify.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.softify.app.theme.MdSpacing
import com.softify.shared.domain.GenreDescriptions
import com.softify.shared.domain.GenreDetailResult
import com.softify.shared.domain.MoodGenreItem
import com.softify.shared.domain.MoodGenreSection
import com.softify.shared.domain.Track
import com.softify.shared.state.SoftifyUiState

private enum class CategoryKind(val label: String) {
    MOOD("Moods & moments"),
    GENRE("Genre"),
}

private data class ExploreCategory(
    val id: String,
    val title: String,
    val kind: CategoryKind,
    val accentColor: Color,
    val cardTint: Color,
    val description: String,
    val shelfTitle: String,
    val blendTitles: List<String>,
    val communityTitles: List<Pair<String, String>>,
    val keywords: List<String>,
)

private val MOOD_CATEGORIES = listOf(
    ExploreCategory(
        id = "mood_chill",
        title = "Chill",
        kind = CategoryKind.MOOD,
        accentColor = Color(0xFF4F8A8B),
        cardTint = Color(0xFF1A2E31),
        description = "Unwind with mellow grooves, late-night lo-fi, and warm acoustic textures.",
        shelfTitle = "Coffee shop blends",
        blendTitles = listOf("Warm Espresso", "Rainy Window", "Velvet Afternoon", "Slow Brew"),
        communityTitles = listOf(
            "Sunday Oat Latte" to "@mochy",
            "Midnight Lo-Fi Study" to "@softify.club",
            "Acoustic Porch" to "@noor.fm",
        ),
        keywords = listOf("chill", "lofi", "ambient", "night", "acoustic", "resonance"),
    ),
    ExploreCategory(
        id = "mood_commute",
        title = "Commute",
        kind = CategoryKind.MOOD,
        accentColor = Color(0xFF5C7AEA),
        cardTint = Color(0xFF1C233B),
        description = "Steady-tempo rhythms and crisp vocals built for trains, highways, and city walks.",
        shelfTitle = "Coffee shop blends",
        blendTitles = listOf("Window Seat", "Metro Pulse", "Morning Transit", "City Lights"),
        communityTitles = listOf(
            "8AM Express" to "@kael.wav",
            "Highway Sunset" to "@mochy",
            "Subway Headphones" to "@aria.mp3",
        ),
        keywords = listOf("drive", "city", "midnight", "nightcall", "blinding"),
    ),
    ExploreCategory(
        id = "mood_energize",
        title = "Energize",
        kind = CategoryKind.MOOD,
        accentColor = Color(0xFFE07A5F),
        cardTint = Color(0xFF35201B),
        description = "Bright synths, punchy drums, and high-voltage hooks to kickstart your momentum.",
        shelfTitle = "Coffee shop blends",
        blendTitles = listOf("Double Shot", "Voltage Pop", "Sunrise Sprint", "Neon Drive"),
        communityTitles = listOf(
            "Morning Kickstart" to "@mochy",
            "Main Character Walk" to "@tara.mix",
            "Zero Snooze" to "@softify.club",
        ),
        keywords = listOf("starboy", "blinding", "lights", "dance", "up"),
    ),
    ExploreCategory(
        id = "mood_feel_good",
        title = "Feel good",
        kind = CategoryKind.MOOD,
        accentColor = Color(0xFFF2B138),
        cardTint = Color(0xFF332814),
        description = "Sun-drenched melodies, uplifting choruses, and effortless good-mood classics.",
        shelfTitle = "Coffee shop blends",
        blendTitles = listOf("Golden Hour", "Easy Smiles", "Daylight Pop", "Peach Soda"),
        communityTitles = listOf(
            "Windows Down" to "@mochy",
            "Serotonin Boost" to "@sana.sounds",
            "Weekend Brunch" to "@dev.fm",
        ),
        keywords = listOf("good", "happy", "sun", "pop", "dreaming"),
    ),
    ExploreCategory(
        id = "mood_focus",
        title = "Focus",
        kind = CategoryKind.MOOD,
        accentColor = Color(0xFF6B9080),
        cardTint = Color(0xFF1B2823),
        description = "Distraction-free instrumentals, minimal electronics, and deep-work soundscapes.",
        shelfTitle = "Coffee shop blends",
        blendTitles = listOf("Deep Work", "Quiet Desk", "Flow State", "Paper & Ink"),
        communityTitles = listOf(
            "Coding Till 2AM" to "@softify.club",
            "Library Silence" to "@mochy",
            "Analog Focus" to "@synth.lab",
        ),
        keywords = listOf("focus", "resonance", "instrumental", "synth", "ambient"),
    ),
    ExploreCategory(
        id = "mood_gaming",
        title = "Gaming",
        kind = CategoryKind.MOOD,
        accentColor = Color(0xFF9B5DE5),
        cardTint = Color(0xFF281B38),
        description = "Adrenaline-fueled synthwave, bass-heavy drops, and boss-fight soundtracks.",
        shelfTitle = "Coffee shop blends",
        blendTitles = listOf("Arcade Rush", "Cyber Lobby", "Final Boss", "Ranked Queue"),
        communityTitles = listOf(
            "Late Night Ranked" to "@mochy",
            "Synthwave Overdrive" to "@kav.fan",
            "Clutch Mode" to "@zero.ping",
        ),
        keywords = listOf("nightcall", "kavinsky", "synth", "electronic", "bass"),
    ),
    ExploreCategory(
        id = "mood_party",
        title = "Party",
        kind = CategoryKind.MOOD,
        accentColor = Color(0xFFE63973),
        cardTint = Color(0xFF361724),
        description = "Floor-filling anthems, club edits, and nonstop transitions for after-hours energy.",
        shelfTitle = "Coffee shop blends",
        blendTitles = listOf("Club Midnight", "Afterparty", "Bassline Room", "Rooftop Set"),
        communityTitles = listOf(
            "House Party 2026" to "@mochy",
            "Friday 11PM" to "@dj.rohan",
            "Disco Ball" to "@softify.club",
        ),
        keywords = listOf("party", "club", "dance", "starboy", "weeknd"),
    ),
    ExploreCategory(
        id = "mood_romance",
        title = "Romance",
        kind = CategoryKind.MOOD,
        accentColor = Color(0xFFD96B82),
        cardTint = Color(0xFF341C22),
        description = "Intimate ballads, velvet R&B, and timeless love songs for slow evenings.",
        shelfTitle = "Coffee shop blends",
        blendTitles = listOf("Candlelight", "Slow Dance", "Rosewood", "Late Text"),
        communityTitles = listOf(
            "2AM Slow Jams" to "@mochy",
            "Ishq & Rain" to "@arijit.archive",
            "Velvet R&B" to "@meera.fm",
        ),
        keywords = listOf("tum hi ho", "arijit", "love", "romance", "slow"),
    ),
    ExploreCategory(
        id = "mood_sad",
        title = "Sad",
        kind = CategoryKind.MOOD,
        accentColor = Color(0xFF5E7494),
        cardTint = Color(0xFF1A222E),
        description = "Heartfelt vocals, rainy-day piano, and cathartic tracks when you need to feel it.",
        shelfTitle = "Coffee shop blends",
        blendTitles = listOf("Blue Hour", "Empty Train", "Soft Rain", "3AM Thoughts"),
        communityTitles = listOf(
            "Crying in the Uber" to "@mochy",
            "Melancholy Hindi" to "@naina.wav",
            "Rainy Acoustics" to "@softify.club",
        ),
        keywords = listOf("tum hi ho", "sad", "rain", "blue", "hurry"),
    ),
    ExploreCategory(
        id = "mood_workout",
        title = "Workout",
        kind = CategoryKind.MOOD,
        accentColor = Color(0xFFE85D3F),
        cardTint = Color(0xFF361D17),
        description = "Relentless BPMs, heavy 808s, and PR-chasing anthems to power every set.",
        shelfTitle = "Coffee shop blends",
        blendTitles = listOf("PR Day", "140 BPM", "Cardio Burn", "Heavy Iron"),
        communityTitles = listOf(
            "Gym Rage Mix" to "@mochy",
            "5K Tempo Run" to "@kiran.run",
            "Beast Mode" to "@softify.club",
        ),
        keywords = listOf("workout", "hip-hop", "blinding", "starboy", "bass"),
    ),
)

private val GENRE_CATEGORIES = listOf(
    ExploreCategory(
        id = "genre_african",
        title = "African",
        kind = CategoryKind.GENRE,
        accentColor = Color(0xFFE08D3C),
        cardTint = Color(0xFF332315),
        description = "Afrobeats, Amapiano log drums, and vibrant rhythms from Lagos to Johannesburg.",
        shelfTitle = "Curated blends",
        blendTitles = listOf("Lagos Nights", "Amapiano Groove", "Accra Sun", "Afro Fusion"),
        communityTitles = listOf(
            "Amapiano Essentials" to "@mochy",
            "Afrobeats Summer" to "@tunde.fm",
            "Alté Wave" to "@softify.club",
        ),
        keywords = listOf("afro", "african", "groove"),
    ),
    ExploreCategory(
        id = "genre_arabic",
        title = "Arabic",
        kind = CategoryKind.GENRE,
        accentColor = Color(0xFFC98A4B),
        cardTint = Color(0xFF2E2216),
        description = "Modern Arab pop, Levantine indie, and oud-infused electronic productions.",
        shelfTitle = "Curated blends",
        blendTitles = listOf("Cairo Dusk", "Beirut Indie", "Desert Oud", "Maghreb Beats"),
        communityTitles = listOf(
            "Levantine Chill" to "@mochy",
            "Arabic Pop Now" to "@layla.wav",
            "Red Sea Synth" to "@softify.club",
        ),
        keywords = listOf("arabic", "cairo", "oud"),
    ),
    ExploreCategory(
        id = "genre_desi_hip_hop",
        title = "Desi hip-hop",
        kind = CategoryKind.GENRE,
        accentColor = Color(0xFFE26D5A),
        cardTint = Color(0xFF351D1A),
        description = "Hard-hitting 808s, Urdu & Punjabi bars, and street anthems from the subcontinent.",
        shelfTitle = "Curated blends",
        blendTitles = listOf("Gully Cypher", "Punjabi 808s", "Delhi Underground", "Karachi Bars"),
        communityTitles = listOf(
            "Desi Rap Rotation" to "@mochy",
            "Seedhe & Divine" to "@kabir.bars",
            "Late Night Cypher" to "@softify.club",
        ),
        keywords = listOf("desi", "hip-hop", "rap", "punjabi", "hindi"),
    ),
    ExploreCategory(
        id = "genre_dance_electronic",
        title = "Dance & electronic",
        kind = CategoryKind.GENRE,
        accentColor = Color(0xFF4CC9F0),
        cardTint = Color(0xFF172C36),
        description = "French touch, melodic house, synthwave, and club-ready electronic cuts.",
        shelfTitle = "Curated blends",
        blendTitles = listOf("OutRun Synth", "Melodic House", "Warehouse 4AM", "Neon Pulse"),
        communityTitles = listOf(
            "Midnight Synthwave" to "@mochy",
            "Kavinsky & Friends" to "@electro.club",
            "Deep House Terrace" to "@softify.club",
        ),
        keywords = listOf("kavinsky", "m83", "home", "resonance", "nightcall", "electronic"),
    ),
    ExploreCategory(
        id = "genre_hindi",
        title = "Hindi",
        kind = CategoryKind.GENRE,
        accentColor = Color(0xFFE07A5F),
        cardTint = Color(0xFF331E19),
        description = "Chart-topping Bollywood ballads, indie Hindi gems, and timeless film soundtracks.",
        shelfTitle = "Curated blends",
        blendTitles = listOf("Monsoon Hindi", "Arijit Essentials", "90s Gold", "Indie Mehfil"),
        communityTitles = listOf(
            "Bollywood Late Night" to "@mochy",
            "Hindi Acoustic" to "@riya.fm",
            "Aashiqui Classics" to "@softify.club",
        ),
        keywords = listOf("tum hi ho", "arijit", "aashiqui", "hindi"),
    ),
    ExploreCategory(
        id = "genre_hip_hop",
        title = "Hip-hop",
        kind = CategoryKind.GENRE,
        accentColor = Color(0xFFD4A34A),
        cardTint = Color(0xFF2F2515),
        description = "Boom-bap classics, melodic trap, and lyric-driven rap from every coast.",
        shelfTitle = "Curated blends",
        blendTitles = listOf("808s & Brass", "Lyricist Lounge", "Trap Soul", "Crate Diggers"),
        communityTitles = listOf(
            "Rap Rotation" to "@mochy",
            "90s Boom Bap" to "@marcus.vinyl",
            "Midnight Trap" to "@softify.club",
        ),
        keywords = listOf("hip-hop", "rap", "starboy", "weeknd"),
    ),
    ExploreCategory(
        id = "genre_indie",
        title = "Indie",
        kind = CategoryKind.GENRE,
        accentColor = Color(0xFF81B29A),
        cardTint = Color(0xFF1B2B24),
        description = "Dream-pop guitars, bedroom productions, and left-of-center festival favorites.",
        shelfTitle = "Curated blends",
        blendTitles = listOf("Dream Pop", "Bedroom Tapes", "M83 Skies", "Cassette Club"),
        communityTitles = listOf(
            "Indie Midnight" to "@mochy",
            "Shoelace & Reverb" to "@claire.wav",
            "Festival Echoes" to "@softify.club",
        ),
        keywords = listOf("m83", "midnight city", "indie", "dreaming", "home"),
    ),
    ExploreCategory(
        id = "genre_jazz",
        title = "Jazz",
        kind = CategoryKind.GENRE,
        accentColor = Color(0xFFB5835A),
        cardTint = Color(0xFF2B2018),
        description = "Smoky saxophones, Blue Note quartets, and modern nu-jazz instrumentals.",
        shelfTitle = "Curated blends",
        blendTitles = listOf("Velvet Brass", "Tokyo Jazz Bar", "Rainy Quartet", "Nu-Jazz Brew"),
        communityTitles = listOf(
            "Midnight Sax" to "@mochy",
            "Coffee & Coltrane" to "@miles.club",
            "Vinyl Trio" to "@softify.club",
        ),
        keywords = listOf("jazz", "sax", "blue"),
    ),
    ExploreCategory(
        id = "genre_kpop",
        title = "K-Pop",
        kind = CategoryKind.GENRE,
        accentColor = Color(0xFFE67FB2),
        cardTint = Color(0xFF331C28),
        description = "High-gloss choreography anthems, Seoul R&B, and chart-dominating hooks.",
        shelfTitle = "Curated blends",
        blendTitles = listOf("Seoul Lights", "Bias List", "K-R&B Night", "Encore Stage"),
        communityTitles = listOf(
            "Seoul Pop 2026" to "@mochy",
            "Late Night K-R&B" to "@jiyeon.fm",
            "Main Stage" to "@softify.club",
        ),
        keywords = listOf("k-pop", "kpop", "seoul", "pop"),
    ),
    ExploreCategory(
        id = "genre_pop",
        title = "Pop",
        kind = CategoryKind.GENRE,
        accentColor = Color(0xFF6C8AE4),
        cardTint = Color(0xFF1C2338),
        description = "Global smash hits, synth-pop earworms, and shimmering stadium choruses.",
        shelfTitle = "Curated blends",
        blendTitles = listOf("Pop Rising", "After Hours", "Neon Chorus", "Top 40 Now"),
        communityTitles = listOf(
            "Pop Perfection" to "@mochy",
            "After Hours Vibes" to "@weeknd.xo",
            "Chart Radar" to "@softify.club",
        ),
        keywords = listOf("weeknd", "blinding", "starboy", "pop"),
    ),
    ExploreCategory(
        id = "genre_rock",
        title = "Rock",
        kind = CategoryKind.GENRE,
        accentColor = Color(0xFFD1495B),
        cardTint = Color(0xFF31181D),
        description = "Overdriven guitars, arena anthems, and alt-rock staples across the decades.",
        shelfTitle = "Curated blends",
        blendTitles = listOf("Garage Fuzz", "90s Alt", "Stadium Riff", "Vinyl Rock"),
        communityTitles = listOf(
            "Classic Riff Vault" to "@mochy",
            "Alt Rock 2000s" to "@sam.guitar",
            "Late Night Amps" to "@softify.club",
        ),
        keywords = listOf("rock", "guitar", "alt"),
    ),
    ExploreCategory(
        id = "genre_rnb",
        title = "R&B & soul",
        kind = CategoryKind.GENRE,
        accentColor = Color(0xFF9E7BB5),
        cardTint = Color(0xFF261E2F),
        description = "Silky falsettos, neo-soul chords, and atmospheric after-hours R&B.",
        shelfTitle = "Curated blends",
        blendTitles = listOf("Silk & 808", "Neo-Soul Lounge", "Midnight XO", "Warm Rhodes"),
        communityTitles = listOf(
            "After Hours R&B" to "@mochy",
            "Velvet Soul" to "@maya.rnb",
            "90s Slow Jams" to "@softify.club",
        ),
        keywords = listOf("weeknd", "soul", "r&b", "after hours"),
    ),
)

@Composable
fun SearchScreen(
    state: SoftifyUiState,
    onQueryChange: (String) -> Unit,
    onToggleShowVariants: (Boolean) -> Unit,
    onPlayTrack: (Track) -> Unit,
    onToggleLike: (String) -> Unit,
    onRecognizeTrack: () -> Unit = {},
    onLoadMoodsAndGenres: () -> Unit = {},
    onOpenGenreDetail: (String, String?) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val allTracks = remember(state.recommendations, state.libraryTracks) {
        (state.recommendations + state.libraryTracks).distinctBy { it.id }
    }
    var selectedCategory by remember { mutableStateOf<ExploreCategory?>(null) }
    var showProfileDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (state.moodGenres.isEmpty() && !state.isLoadingMoodsAndGenres) {
            onLoadMoodsAndGenres()
        }
    }

    val showingQueryResults = state.searchQuery.isNotBlank()

    Box(modifier = modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = when {
                showingQueryResults -> "results"
                selectedCategory != null -> "detail_${selectedCategory?.id}"
                else -> "browse"
            },
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "search_screen_mode",
        ) { mode ->
            when {
                mode == "results" -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        SearchPillHeader(
                            query = state.searchQuery,
                            username = state.username,
                            shazamRecognizing = state.shazamRecognizing,
                            onQueryChange = onQueryChange,
                            onRecognizeTrack = onRecognizeTrack,
                            onProfileClick = { showProfileDialog = true },
                        )
                        ShazamResultBanner(
                            result = state.lastShazamResult,
                            onSearchResult = onQueryChange,
                        )
                        LiveSearchResultsView(
                            state = state,
                            onQueryChange = onQueryChange,
                            onToggleShowVariants = onToggleShowVariants,
                            onPlayTrack = onPlayTrack,
                            onToggleLike = onToggleLike,
                        )
                    }
                }

                selectedCategory != null -> {
                    CategoryDetailView(
                        category = selectedCategory!!,
                        allTracks = allTracks,
                        currentTrackId = state.queue.currentTrack?.id,
                        genreDetail = state.selectedGenreDetail,
                        isLoadingDetail = state.isLoadingGenreDetail,
                        onBack = { selectedCategory = null },
                        onPlayTrack = onPlayTrack,
                        onToggleLike = onToggleLike,
                        onSearchPlaylist = onQueryChange,
                    )
                }

                else -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        SearchPillHeader(
                            query = state.searchQuery,
                            username = state.username,
                            shazamRecognizing = state.shazamRecognizing,
                            onQueryChange = onQueryChange,
                            onRecognizeTrack = onRecognizeTrack,
                            onProfileClick = { showProfileDialog = true },
                        )
                        ShazamResultBanner(
                            result = state.lastShazamResult,
                            onSearchResult = onQueryChange,
                        )
                        ExploreBrowseGrid(
                            allTracks = allTracks,
                            moodGenreSections = state.moodGenres,
                            isLoadingMoodsAndGenres = state.isLoadingMoodsAndGenres,
                            onSelectCategory = { category, browseId, params ->
                                selectedCategory = category
                                if (browseId != null) {
                                    onOpenGenreDetail(browseId, params)
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    if (showProfileDialog) {
        AlertDialog(
            onDismissRequest = { showProfileDialog = false },
            title = { Text(state.username) },
            text = {
                Text(
                    text = "Listener ID: USR#${state.profileCardNumber}\nLibrary tracks: ${state.libraryTracks.size}",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(onClick = { showProfileDialog = false }) {
                    Text("Close")
                }
            },
        )
    }
}

@Composable
private fun SearchPillHeader(
    query: String,
    username: String,
    shazamRecognizing: Boolean,
    onQueryChange: (String) -> Unit,
    onRecognizeTrack: () -> Unit,
    onProfileClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MdSpacing.sm, vertical = 12.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            modifier = Modifier
                .weight(1f)
                .height(46.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp),
            ) {
                FlaticonIcon(
                    icon = SoftifyIcon.Search,
                    contentDescription = "Search",
                    size = 18.dp,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.width(10.dp))
                Box(
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier.weight(1f),
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = "Search for tracks, albums, lyrics...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (query.isNotEmpty()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .clickable { onQueryChange("") },
                    ) {
                        Text(
                            text = "×",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        // Shazam / Recognize song button
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(
                    if (shazamRecognizing) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                )
                .border(
                    width = 1.dp,
                    color = if (shazamRecognizing) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    },
                    shape = CircleShape,
                )
                .clickable(enabled = !shazamRecognizing, onClick = onRecognizeTrack),
        ) {
            if (shazamRecognizing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                FlaticonIcon(
                    icon = SoftifyIcon.Music,
                    contentDescription = "Recognize song",
                    size = 18.dp,
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }

        val initial = username.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "L"
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.tertiaryContainer,
                        ),
                    ),
                )
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    shape = CircleShape,
                )
                .clickable(onClick = onProfileClick),
        ) {
            Text(
                text = initial,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun ShazamResultBanner(
    result: String?,
    onSearchResult: (String) -> Unit,
) {
    if (result.isNullOrBlank()) return
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MdSpacing.sm, vertical = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            FlaticonIcon(
                icon = SoftifyIcon.Music,
                contentDescription = null,
                size = 16.dp,
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = "Recognized: $result",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { onSearchResult(result) }) {
                Text("Search")
            }
        }
    }
}

private fun MoodGenreItem.toExploreCategory(sectionTitle: String): ExploreCategory {
    val rawColor = stripeColor
    val argb = if ((rawColor ushr 24) == 0L) (rawColor or 0xFF000000L) else rawColor
    val accent = Color(argb.toInt())
    val cardTint = lerp(Color(0xFF161822), accent, 0.24f)
    val kind = if (sectionTitle.contains("mood", ignoreCase = true)) CategoryKind.MOOD else CategoryKind.GENRE
    val key = title.lowercase()
    val description = GenreDescriptions.descriptions[key]
        ?: "Explore curated $title mixes, playlists, and top songs."
    return ExploreCategory(
        id = browseId,
        title = title,
        kind = kind,
        accentColor = accent,
        cardTint = cardTint,
        description = description,
        shelfTitle = if (kind == CategoryKind.MOOD) "Mood mixes" else "Curated blends",
        blendTitles = listOf("$title Mix", "$title Essentials", "Late Night $title", "$title Radio"),
        communityTitles = listOf(
            "$title Rotation" to "@softify.club",
            "Best of $title" to "@mochy",
            "$title Sessions" to "@fm.curated",
        ),
        keywords = listOf(key),
    )
}

@Composable
private fun ExploreBrowseGrid(
    allTracks: List<Track>,
    moodGenreSections: List<MoodGenreSection>,
    isLoadingMoodsAndGenres: Boolean,
    onSelectCategory: (ExploreCategory, String?, String?) -> Unit,
) {
    val moodPairs = remember { MOOD_CATEGORIES.chunked(2) }
    val genrePairs = remember { GENRE_CATEGORIES.chunked(2) }

    LazyColumn(
        contentPadding = PaddingValues(
            start = MdSpacing.sm,
            end = MdSpacing.sm,
            top = 4.dp,
            bottom = MdSpacing.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (isLoadingMoodsAndGenres && moodGenreSections.isEmpty()) {
            item(key = "moods_loading") {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        if (moodGenreSections.isNotEmpty()) {
            moodGenreSections.forEachIndexed { sectionIdx, section ->
                item(key = "section_header_${sectionIdx}_${section.title}") {
                    Text(
                        text = section.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = if (sectionIdx == 0) 4.dp else 14.dp, bottom = 4.dp),
                    )
                }
                val itemPairs = section.items.chunked(2)
                itemsIndexed(itemPairs, key = { idx, _ -> "remote_row_${sectionIdx}_$idx" }) { rowIdx, pair ->
                    val mappedPair = remember(pair, section.title) {
                        pair.map { item -> item to item.toExploreCategory(section.title) }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        mappedPair.forEachIndexed { colIdx, (item, category) ->
                            val tracks = remember(category.id, allTracks) {
                                pickTracksForCategory(category, allTracks, offset = (sectionIdx * 10 + rowIdx) * 2 + colIdx)
                            }
                            CategoryTileCard(
                                category = category,
                                previewTracks = tracks,
                                onClick = { onSelectCategory(category, item.browseId, item.params) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (mappedPair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        } else {
            item(key = "header_moods") {
                Text(
                    text = "Moods & moments",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                )
            }

            itemsIndexed(moodPairs, key = { idx, _ -> "mood_row_$idx" }) { rowIdx, pair ->
                CategoryGridRow(
                    pair = pair,
                    rowSeed = rowIdx,
                    allTracks = allTracks,
                    onSelectCategory = { cat -> onSelectCategory(cat, null, null) },
                )
            }

            item(key = "header_genres") {
                Text(
                    text = "Genres",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
                )
            }

            itemsIndexed(genrePairs, key = { idx, _ -> "genre_row_$idx" }) { rowIdx, pair ->
                CategoryGridRow(
                    pair = pair,
                    rowSeed = rowIdx + 10,
                    allTracks = allTracks,
                    onSelectCategory = { cat -> onSelectCategory(cat, null, null) },
                )
            }
        }
    }
}

@Composable
private fun CategoryGridRow(
    pair: List<ExploreCategory>,
    rowSeed: Int,
    allTracks: List<Track>,
    onSelectCategory: (ExploreCategory) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        pair.forEachIndexed { colIdx, category ->
            val tracks = remember(category.id, allTracks) {
                pickTracksForCategory(category, allTracks, offset = rowSeed * 2 + colIdx)
            }
            CategoryTileCard(
                category = category,
                previewTracks = tracks,
                onClick = { onSelectCategory(category) },
                modifier = Modifier.weight(1f),
            )
        }
        if (pair.size == 1) {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun CategoryTileCard(
    category: ExploreCategory,
    previewTracks: List<Track>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstTrack = previewTracks.getOrNull(0)
    val secondTrack = previewTracks.getOrNull(1) ?: firstTrack

    Box(
        modifier = modifier
            .height(82.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        category.cardTint,
                        category.cardTint.copy(alpha = 0.85f),
                    ),
                ),
            )
            .border(
                width = 1.dp,
                color = category.accentColor.copy(alpha = 0.25f),
                shape = RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onClick),
    ) {
        // Overlapping tilted artwork thumbnails on the right
        Box(
            contentAlignment = Alignment.CenterEnd,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 6.dp),
        ) {
            TrackArtwork(
                coverUrl = secondTrack?.coverUrl,
                title = secondTrack?.title ?: category.title,
                size = 46.dp,
                shape = RoundedCornerShape(8.dp),
                containerColor = category.accentColor.copy(alpha = 0.35f),
                iconTint = Color.White.copy(alpha = 0.85f),
                fallbackIconSize = 18.dp,
                modifier = Modifier
                    .offset(x = (-16).dp, y = 10.dp)
                    .rotate(-12f),
            )
            TrackArtwork(
                coverUrl = firstTrack?.coverUrl,
                title = firstTrack?.title ?: category.title,
                size = 50.dp,
                shape = RoundedCornerShape(8.dp),
                containerColor = category.accentColor.copy(alpha = 0.55f),
                iconTint = Color.White,
                fallbackIconSize = 20.dp,
                modifier = Modifier
                    .offset(x = 4.dp, y = 4.dp)
                    .rotate(10f)
                    .border(
                        width = 1.dp,
                        color = Color.White.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(8.dp),
                    ),
            )
        }

        // Left accent bar + title
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .width(3.dp)
                .height(32.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(category.accentColor),
        )

        Text(
            text = category.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = Color(0xFFF4F4F8),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 12.dp, top = 12.dp, end = 66.dp),
        )
    }
}

@Composable
private fun CategoryDetailView(
    category: ExploreCategory,
    allTracks: List<Track>,
    currentTrackId: String?,
    genreDetail: GenreDetailResult?,
    isLoadingDetail: Boolean,
    onBack: () -> Unit,
    onPlayTrack: (Track) -> Unit,
    onToggleLike: (String) -> Unit,
    onSearchPlaylist: (String) -> Unit,
) {
    val categoryTracks = remember(category.id, allTracks) {
        pickTracksForCategory(category, allTracks, offset = 0)
    }
    val remoteSections = genreDetail?.sections.orEmpty()
    val hasRemoteContent = remoteSections.any { it.tracks.isNotEmpty() || it.playlists.isNotEmpty() }
    val heroTitle = genreDetail?.title?.takeIf { it.isNotBlank() } ?: category.title
    val heroDescription = genreDetail?.description?.takeIf { it.isNotBlank() } ?: category.description
    val surfaceBg = MaterialTheme.colorScheme.background

    Box(modifier = Modifier.fillMaxSize()) {
        // Ambient radial top glow
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            category.accentColor.copy(alpha = 0.38f),
                            category.accentColor.copy(alpha = 0.12f),
                            surfaceBg.copy(alpha = 0f),
                        ),
                        center = Offset(240f, 40f),
                        radius = 680f,
                    ),
                ),
        )

        LazyColumn(
            contentPadding = PaddingValues(bottom = MdSpacing.xl),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "detail_top_bar") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = MdSpacing.sm, vertical = 14.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f))
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                shape = CircleShape,
                            )
                            .clickable(onClick = onBack),
                    ) {
                        Text(
                            text = "←",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }

                    Surface(
                        shape = CircleShape,
                        color = category.accentColor.copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, category.accentColor.copy(alpha = 0.4f)),
                    ) {
                        Text(
                            text = category.kind.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        )
                    }
                }
            }

            if (isLoadingDetail) {
                item(key = "detail_loading") {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            item(key = "detail_hero") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = MdSpacing.sm),
                ) {
                    Text(
                        text = heroTitle,
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = heroDescription,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(MdSpacing.md))
                }
            }

            if (hasRemoteContent) {
                remoteSections.forEachIndexed { secIdx, section ->
                    if (!section.title.isNullOrBlank()) {
                        item(key = "remote_sec_hdr_$secIdx") {
                            Text(
                                text = section.title!!,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = MdSpacing.sm, vertical = 6.dp),
                            )
                        }
                    }

                    if (section.playlists.isNotEmpty()) {
                        item(key = "remote_sec_pl_$secIdx") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = MdSpacing.sm),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(section.playlists, key = { "pl_${secIdx}_${it.id}" }) { playlist ->
                                    BlendShelfCard(
                                        title = playlist.name,
                                        subtitle = playlist.description ?: "${playlist.trackCount} tracks",
                                        coverUrl = null,
                                        accentColor = category.accentColor,
                                        onClick = { onSearchPlaylist(playlist.name) },
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(MdSpacing.md))
                        }
                    }

                    if (section.tracks.isNotEmpty()) {
                        items(section.tracks, key = { "remote_tr_${secIdx}_${it.id}" }) { track ->
                            val isCurrent = currentTrackId == track.id
                            TrackResultRow(
                                track = track,
                                isCurrent = isCurrent,
                                onPlayTrack = onPlayTrack,
                                onToggleLike = onToggleLike,
                            )
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                modifier = Modifier.padding(horizontal = MdSpacing.sm),
                            )
                        }
                    }
                }
            } else {
                // Horizontal shelf: Coffee shop blends / Curated blends
                item(key = "detail_blends_header") {
                    Text(
                        text = category.shelfTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = MdSpacing.sm, vertical = 6.dp),
                    )
                }

                item(key = "detail_blends_row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = MdSpacing.sm),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(category.blendTitles, key = { idx, _ -> "blend_$idx" }) { idx, blendTitle ->
                            val leadTrack = categoryTracks.getOrNull(idx % categoryTracks.size.coerceAtLeast(1))
                            BlendShelfCard(
                                title = blendTitle,
                                subtitle = "${category.title} • ${leadTrack?.artist ?: "Softify Mix"}",
                                coverUrl = leadTrack?.coverUrl,
                                accentColor = category.accentColor,
                                onClick = { leadTrack?.let(onPlayTrack) },
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(MdSpacing.md))
                }

                // Songs shelf
                item(key = "detail_songs_header") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MdSpacing.sm, vertical = 6.dp),
                    ) {
                        Text(
                            text = "Songs",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "${categoryTracks.size} tracks",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                items(categoryTracks.take(6), key = { "detail_song_${it.id}" }) { track ->
                    val isCurrent = currentTrackId == track.id
                    TrackResultRow(
                        track = track,
                        isCurrent = isCurrent,
                        onPlayTrack = onPlayTrack,
                        onToggleLike = onToggleLike,
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        modifier = Modifier.padding(horizontal = MdSpacing.sm),
                    )
                }

                // From the community: 3-art collage cards
                item(key = "detail_community_header") {
                    Spacer(modifier = Modifier.height(MdSpacing.md))
                    Text(
                        text = "From the community",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = MdSpacing.sm, vertical = 6.dp),
                    )
                }

                item(key = "detail_community_row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = MdSpacing.sm),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(category.communityTitles, key = { idx, _ -> "comm_$idx" }) { idx, (title, author) ->
                            val t1 = categoryTracks.getOrNull(idx % categoryTracks.size.coerceAtLeast(1))
                            val t2 = categoryTracks.getOrNull((idx + 1) % categoryTracks.size.coerceAtLeast(1))
                            val t3 = categoryTracks.getOrNull((idx + 2) % categoryTracks.size.coerceAtLeast(1))
                            CommunityCollageCard(
                                title = title,
                                author = author,
                                tracks = listOfNotNull(t1, t2, t3),
                                accentColor = category.accentColor,
                                onClick = { t1?.let(onPlayTrack) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BlendShelfCard(
    title: String,
    subtitle: String,
    coverUrl: String?,
    accentColor: Color,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(146.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
    ) {
        TrackArtwork(
            coverUrl = coverUrl,
            title = title,
            size = 146.dp,
            shape = RoundedCornerShape(14.dp),
            containerColor = accentColor.copy(alpha = 0.28f),
            iconTint = Color.White,
            fallbackIconSize = 32.dp,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CommunityCollageCard(
    title: String,
    author: String,
    tracks: List<Track>,
    accentColor: Color,
    onClick: () -> Unit,
) {
    val t1 = tracks.getOrNull(0)
    val t2 = tracks.getOrNull(1) ?: t1
    val t3 = tracks.getOrNull(2) ?: t2

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier
            .width(184.dp)
            .clickable(onClick = onClick),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            // 3-art collage: 1 tall left tile + 2 stacked right tiles
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(108.dp)
                    .clip(RoundedCornerShape(10.dp)),
            ) {
                TrackArtwork(
                    coverUrl = t1?.coverUrl,
                    title = t1?.title ?: title,
                    shape = RoundedCornerShape(6.dp),
                    containerColor = accentColor.copy(alpha = 0.35f),
                    iconTint = Color.White,
                    fallbackIconSize = 24.dp,
                    modifier = Modifier
                        .weight(1.2f)
                        .fillMaxHeight(),
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    TrackArtwork(
                        coverUrl = t2?.coverUrl,
                        title = t2?.title ?: title,
                        shape = RoundedCornerShape(6.dp),
                        containerColor = accentColor.copy(alpha = 0.25f),
                        iconTint = Color.White,
                        fallbackIconSize = 18.dp,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                    TrackArtwork(
                        coverUrl = t3?.coverUrl,
                        title = t3?.title ?: title,
                        shape = RoundedCornerShape(6.dp),
                        containerColor = accentColor.copy(alpha = 0.18f),
                        iconTint = Color.White,
                        fallbackIconSize = 18.dp,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "$author • Playlist",
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LiveSearchResultsView(
    state: SoftifyUiState,
    onQueryChange: (String) -> Unit,
    onToggleShowVariants: (Boolean) -> Unit,
    onPlayTrack: (Track) -> Unit,
    onToggleLike: (String) -> Unit,
) {
    val results = state.searchResults.map { it.track }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = MdSpacing.sm),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MdSpacing.xs),
            modifier = Modifier.fillMaxWidth(),
        ) {
            AssistChip(
                onClick = {},
                label = {
                    Text("Intent: ${state.searchIntent.name.lowercase().replaceFirstChar { it.uppercase() }}")
                },
            )
            FilterChip(
                selected = !state.showSearchVariants,
                onClick = { onToggleShowVariants(!state.showSearchVariants) },
                label = {
                    Text(if (state.showSearchVariants) "All Versions" else "Originals Only")
                },
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "${results.size} tracks",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(modifier = Modifier.height(MdSpacing.xs))

        if (state.isSearchingOnline) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Spacer(modifier = Modifier.height(MdSpacing.xs))
        }

        if (results.isEmpty() && !state.isSearchingOnline) {
            Column(
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(MdSpacing.md),
            ) {
                Text(
                    text = "No matches for \"${state.searchQuery}\"",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Try a track title, artist, album, or lyric line.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(12.dp))
                TextButton(onClick = { onQueryChange("") }) {
                    Text("Back to Moods & Genres")
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = MdSpacing.xl),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(results, key = { it.id }) { track ->
                    val isCurrent = state.queue.currentTrack?.id == track.id
                    TrackResultRow(
                        track = track,
                        isCurrent = isCurrent,
                        onPlayTrack = onPlayTrack,
                        onToggleLike = onToggleLike,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

@Composable
private fun TrackResultRow(
    track: Track,
    isCurrent: Boolean,
    onPlayTrack: (Track) -> Unit,
    onToggleLike: (String) -> Unit,
) {
    val subtitle = buildString {
        append(listOfNotNull(track.artist, track.album).joinToString(" • "))
        val lyric = track.matchedLyricSnippet
        if (track.isLyricsMatch && !lyric.isNullOrBlank()) {
            append("  ·  \"$lyric\"")
        }
    }

    ListItem(
        headlineContent = {
            Text(
                text = track.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        },
        supportingContent = {
            Text(
                text = subtitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingContent = {
            TrackArtwork(
                coverUrl = track.coverUrl,
                title = track.title,
                size = 44.dp,
                shape = MaterialTheme.shapes.small,
            )
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = formatDurationMs(track.durationMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                IconButton(onClick = { onToggleLike(track.id) }) {
                    FlaticonIcon(
                        icon = SoftifyIcon.Heart,
                        contentDescription = "Toggle Favorite",
                        size = 18.dp,
                        tint = if (track.isLiked) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        },
        modifier = Modifier.clickable { onPlayTrack(track) },
    )
}

private fun pickTracksForCategory(
    category: ExploreCategory,
    allTracks: List<Track>,
    offset: Int,
): List<Track> {
    if (allTracks.isEmpty()) return emptyList()
    val matched = allTracks.filter { track ->
        val haystack = "${track.title} ${track.artist} ${track.album.orEmpty()}".lowercase()
        category.keywords.any { kw -> haystack.contains(kw) }
    }
    val remaining = allTracks.filterNot { it in matched }
    val rotated = if (remaining.isNotEmpty()) {
        val shift = offset % remaining.size
        remaining.drop(shift) + remaining.take(shift)
    } else {
        emptyList()
    }
    return (matched + rotated).distinctBy { it.id }
}
