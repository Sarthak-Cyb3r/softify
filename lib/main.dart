import 'dart:convert';
import 'package:audio_service/audio_service.dart';
import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:path_provider/path_provider.dart';
import 'core/native/softify_rust_core.dart';
import 'data/catalog/keyless_youtube_catalog.dart';
import 'data/database/app_database.dart';
import 'data/player/softify_audio_handler.dart';
import 'data/repositories/background_download_repository.dart';
import 'data/repositories/drift_event_logger.dart';
import 'data/repositories/drift_library_repository.dart';
import 'data/recommendations/automix_tail_reorderer.dart';
import 'data/recommendations/drift_taste_profile_repository.dart';
import 'data/resolvers/hybrid_stream_resolver.dart';
import 'data/resolvers/monochrome_stream_resolver.dart';
import 'data/services/spotify_api_service.dart';
import 'data/services/spotify_auth_service.dart';
import 'features/podcasts/data/podcast_metadata_service.dart';
import 'features/podcasts/data/podcast_rss_resolver.dart';
import 'features/podcasts/presentation/podcast_controller.dart';
import 'presentation/providers/equalizer_providers.dart';
import 'presentation/providers/player_providers.dart';
import 'presentation/providers/spatial_fx_provider.dart';
import 'presentation/providers/ui_style_provider.dart';
import 'data/lyrics/composite_lyrics_provider.dart';
import 'data/lyrics/spotify_lyrics_provider.dart';
import 'dart:io';
import 'data/player/linux_audio_backend.dart';
import 'package:audio_service_mpris/audio_service_mpris.dart';
import 'package:just_audio_media_kit/just_audio_media_kit.dart';
import 'presentation/screens/app_scaffold.dart';
import 'domain/entities/audio_quality_preset.dart';
import 'services/lyrics/better_lyrics_provider.dart';
import 'services/lyrics/lyricsplus_lyrics_provider.dart';
import 'services/lyrics/paxsenix_lyrics_provider.dart';
import 'services/lyrics/simpmusic_lyrics_provider.dart';
import 'services/lyrics/unison_lyrics_provider.dart';
import 'services/animated_artwork_service.dart';

void main() async {
  WidgetsFlutterBinding.ensureInitialized();

  // Initialize media_kit audio backend with Linux DSP equalizer support & MPRIS 2 D-Bus
  if (Platform.isLinux) {
    SoftifyLinuxMediaKit.ensureInitialized();
    AudioServiceMpris.init(
      dBusName: 'softify',
      identity: 'Softify',
      desktopEntry: 'softify',
      canGoNext: true,
      canGoPrevious: true,
      canPlay: true,
      canPause: true,
      canControl: true,
    );
  } else {
    JustAudioMediaKit.ensureInitialized(
      linux: false,
      windows: true,
      android: false,
      iOS: false,
      macOS: false,
    );
  }

  // Fine-tune image decoding cache for smooth 60fps on mid-range devices (e.g. Moto G34)
  PaintingBinding.instance.imageCache.maximumSize = 150;
  PaintingBinding.instance.imageCache.maximumSizeBytes = 60 * 1024 * 1024; // 60 MB

  // Enforce pristine dark system UI without green edges or lines
  SystemChrome.setSystemUIOverlayStyle(
    const SystemUiOverlayStyle(
      statusBarColor: Colors.transparent,
      statusBarIconBrightness: Brightness.light,
      systemNavigationBarColor: Color(0xFF121212),
      systemNavigationBarIconBrightness: Brightness.light,
      systemNavigationBarDividerColor: Colors.transparent,
    ),
  );

  // 1. Core Data Persistence & Repositories
  final db = AppDatabase();
  final authService = SpotifyAuthService(db: db);
  final spotifyApi = SpotifyApiService(authService: authService);
  final eventLogger = DriftEventLogger(db: db);
  final tasteRepo = DriftTasteProfileRepository(db);
  final libraryRepo = DriftLibraryRepository(db);
  final podcastMetadata = PodcastMetadataService();
  final podcastResolver = PodcastRssResolver(metadataService: podcastMetadata);
  final streamResolver = HybridStreamResolver(podcastResolver: podcastResolver);
  final catalogRepo = KeylessYouTubeCatalog(spotifyApi: spotifyApi);
  final downloadRepo = BackgroundDownloadRepository(
    db: db,
    streamResolver: streamResolver,
    libraryRepo: libraryRepo,
  );

  final compositeLyricsEngine = CompositeLyricsProvider(
    betterLyrics: BetterLyricsProvider(),
    paxsenix: PaxsenixLyricsProvider(),
    lyricsPlus: LyricsPlusLyricsProvider(),
    unison: UnisonLyricsProvider(),
    simpmusic: SimpMusicLyricsProvider(),
    spotify: SpotifyLyricsProvider(
      spotifyApi: spotifyApi,
      authService: authService,
      db: db,
    ),
  );

  // Restore persisted audio quality preset
  AudioQualityPreset initialQuality = AudioQualityPreset.standard;
  try {
    final qualityRow = await (db.select(db.settings)
          ..where((t) => t.key.equals('audio_quality')))
        .getSingleOrNull();
    if (qualityRow != null) {
      initialQuality = qualityRow.value == 'high'
          ? AudioQualityPreset.high
          : (qualityRow.value == 'low'
              ? AudioQualityPreset.low
              : AudioQualityPreset.standard);
    }
  } catch (_) {}

  // 2. Audio Service Startup Dependency Injection (D6 / D14)
  final audioHandler = await AudioService.init(
    builder: () => SoftifyAudioHandler(
      streamResolver: streamResolver,
      libraryRepo: libraryRepo,
      downloadRepo: downloadRepo,
      catalogRepo: catalogRepo,
      eventLogger: eventLogger,
      tasteRepo: tasteRepo,
      automixTailReorderer: AutomixTailReorderer(),
      lyricsProvider: compositeLyricsEngine,
      qualityPreset: initialQuality,
    ),
    config: const AudioServiceConfig(
      androidNotificationChannelId: 'softify',
      androidNotificationChannelName: 'Softify',
      androidNotificationChannelDescription: 'Softify Background Media Playback',
      androidNotificationIcon: 'drawable/ic_notification',
      notificationColor: Color(0xFFED5564),
      androidNotificationOngoing: false,
      androidStopForegroundOnPause: false,
    ),
  );

  // Restore user-configured Monochrome FLAC servers (Conductor v2 / Streamer / Relay)
  try {
    final serversRow = await (db.select(db.settings)
          ..where((t) => t.key.equals('monochrome_servers')))
        .getSingleOrNull();
    if (serversRow != null) {
      final decoded = jsonDecode(serversRow.value);
      if (decoded is List) {
        MonochromeStreamResolver.setServers(
          decoded.whereType<String>().toList(),
        );
      }
    }
  } catch (_) {}

  // Restore persisted DJ Crossfade duration into audio handler
  try {
    final crossfadeRow = await (db.select(db.settings)
          ..where((t) => t.key.equals('crossfade_duration')))
        .getSingleOrNull();
    if (crossfadeRow != null) {
      final sec = int.tryParse(crossfadeRow.value) ?? 0;
      audioHandler.setCrossfadeSeconds(sec);
    }
  } catch (_) {}

  // Initialize animated artwork cache
  AnimatedArtworkService.instance.initialize();

  // Avoid spinning up an idle duplicate Tokio multi-thread runtime + Rust audio engine
  // alongside libmpv on Linux (wastes CPU/RAM on low-spec desktops). Flip to true once
  // live playback is routed exclusively through SoftifyRustCore.
  const bool kUseRustPlaybackEngine = false;
  if (kUseRustPlaybackEngine) {
    try {
      final supportDir = await getApplicationSupportDirectory();
      SoftifyRustCore.instance.init(supportDir.path);
    } catch (_) {}
  }

  runApp(
    ProviderScope(
      overrides: [
        databaseProvider.overrideWithValue(db),
        eventLoggerProvider.overrideWithValue(eventLogger),
        libraryRepositoryProvider.overrideWithValue(libraryRepo),
        downloadRepositoryProvider.overrideWithValue(downloadRepo),
        streamResolverProvider.overrideWithValue(streamResolver),
        podcastMetadataServiceProvider.overrideWithValue(podcastMetadata),
        podcastRssResolverProvider.overrideWithValue(podcastResolver),
        spotifyApiServiceProvider.overrideWithValue(spotifyApi),
        catalogRepositoryProvider.overrideWithValue(catalogRepo),
        audioHandlerProvider.overrideWithValue(audioHandler),
        lyricsProvider.overrideWithValue(compositeLyricsEngine),
      ],
      child: const SoftifyApp(),
    ),
  );
}

class SoftifyApp extends ConsumerStatefulWidget {
  const SoftifyApp({super.key});

  @override
  ConsumerState<SoftifyApp> createState() => _SoftifyAppState();
}

class _SoftifyAppState extends ConsumerState<SoftifyApp> {
  late final AppLifecycleListener _lifecycleListener;

  @override
  void initState() {
    super.initState();
    _lifecycleListener = AppLifecycleListener(
      onDetach: () {
        ref.read(audioHandlerProvider).stop();
      },
    );
  }

  @override
  void dispose() {
    _lifecycleListener.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final activeTheme = ref.watch(uiThemeDataProvider);
    // Eagerly hydrate EQ & Spatial Audio Lab DSP on app startup so saved effects
    // apply immediately without needing to open the Audio Lab screen first.
    ref.watch(equalizerProvider);
    ref.watch(spatialFxProvider);

    return MaterialApp(
      title: 'Softify',
      debugShowCheckedModeBanner: false,
      scrollBehavior: const MaterialScrollBehavior().copyWith(
        overscroll: false,
        dragDevices: {
          PointerDeviceKind.touch,
          PointerDeviceKind.mouse,
          PointerDeviceKind.trackpad,
          PointerDeviceKind.stylus,
        },
      ),
      theme: activeTheme,
      home: const AppScaffold(),
    );
  }
}
