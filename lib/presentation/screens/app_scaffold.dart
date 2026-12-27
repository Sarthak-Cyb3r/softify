import 'dart:async';
import 'dart:io';
import 'dart:ui';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../providers/player_providers.dart';
import '../theme/app_theme.dart';
import '../widgets/bouncing_scale_button.dart';
import '../widgets/desktop_player_bar.dart';
import '../widgets/desktop_sidebar.dart';
import '../widgets/mini_player.dart';
import '../widgets/shared/aurora_background.dart';
import 'music_screensaver_screen.dart';
import '../../features/podcasts/domain/parse_podcast_link.dart';
import '../../features/podcasts/presentation/podcast_controller.dart';
import '../../features/podcasts/presentation/podcast_page.dart';
import '../../features/youtube/data/share_intent_service.dart';
import '../../features/youtube/domain/parse_youtube_link.dart';
import '../../features/youtube/presentation/youtube_controller.dart';
import '../../features/youtube/presentation/youtube_page.dart';
import '../widgets/slim_bottom_nav_bar.dart';
import 'home_screen.dart';
import 'library_screen.dart';
import 'search_screen.dart';
import 'settings_screen.dart';
import 'equalizer_screen.dart';
import '../providers/settings_providers.dart';
import '../../data/database/app_database.dart';
import '../../domain/ports/i_update_checker.dart';
import '../providers/device_control_providers.dart';
import '../../data/services/device_control_service.dart';
import '../widgets/terms_and_conditions_dialog.dart';
import '../widgets/update_notification_banner.dart';
import '../widgets/update_changelog_sheet.dart';
import '../widgets/lyrics_view.dart';
import '../widgets/queue_bottom_sheet.dart';
import '../../features/qol/keyboard_shortcuts_dialog.dart';
import '../../features/qol/desktop/pip_floating_mini_player.dart' hide SharedPreferences;
import '../../features/qol/dsp/quick_preset_cycler.dart';
import 'device_blocked_screen.dart';

/// Centralized application tab icon registry for consistent styling and quick theme swaps
class AppTabIcons {
  static const IconData youtube = Icons.smart_display_outlined;
  static const IconData youtubeActive = Icons.smart_display_rounded;
  static const IconData podcasts = Icons.podcasts_outlined;
  static const IconData podcastsActive = Icons.podcasts_rounded;
}

/// Adaptive Application Shell supporting:
/// - Desktop Linux UI (Width >= 800px): Persistent left navigation sidebar,
///   full-width bottom player bar, and global keyboard shortcuts.
/// - Mobile UI (Width < 800px): Bottom navigation bar and docked MiniPlayer.
class AppScaffold extends ConsumerStatefulWidget {
  const AppScaffold({super.key});

  @override
  ConsumerState<AppScaffold> createState() => _AppScaffoldState();
}

class _AppScaffoldState extends ConsumerState<AppScaffold> {
  static String? _sessionNotifiedUpdateTag;
  int _currentIndex = 0;
  bool _isScreensaverOpen = false;
  Timer? _screensaverIdleTimer;
  int _lastScreensaverResetMs = 0;
  bool _showUpdateBanner = false;

  Future<void> _checkUpdateBanner() async {
    try {
      final db = ref.read(databaseProvider);
      final row = await (db.select(db.settings)
            ..where((t) => t.key.equals('last_seen_app_version')))
          .getSingleOrNull();
      final lastSeen = row?.value;
      if (lastSeen != kAppVersion && mounted) {
        setState(() {
          _showUpdateBanner = true;
        });
      }
    } catch (_) {}
  }

  void _dismissUpdateBanner() {
    if (!_showUpdateBanner) return;
    setState(() {
      _showUpdateBanner = false;
    });
    try {
      final db = ref.read(databaseProvider);
      db.into(db.settings).insertOnConflictUpdate(
        const SettingRow(key: 'last_seen_app_version', value: kAppVersion),
      );
    } catch (_) {}
  }

  void _resetScreensaverIdleTimerThrottled() {
    final now = DateTime.now().millisecondsSinceEpoch;
    if (now - _lastScreensaverResetMs < 1500) return;
    _lastScreensaverResetMs = now;
    _resetScreensaverIdleTimer();
  }

  void _resetScreensaverIdleTimer() {
    _screensaverIdleTimer?.cancel();
    final config = ref.read(screensaverConfigProvider);
    if (!config.enabled || config.timeoutSeconds <= 0) return;

    _screensaverIdleTimer = Timer(Duration(seconds: config.timeoutSeconds), () {
      if (!mounted || _isScreensaverOpen) return;
      final isPlaying = ref.read(playbackStateStreamProvider).value?.playing ?? false;
      final currentTrack = ref.read(currentTrackProvider).value;
      if (isPlaying && currentTrack != null) {
        _launchScreensaver();
      }
    });
  }

  void _launchScreensaver() {
    if (_isScreensaverOpen || !mounted) return;
    _isScreensaverOpen = true;
    _screensaverIdleTimer?.cancel();
    Navigator.of(context).push(
      PageRouteBuilder(
        pageBuilder: (context, anim, secAnim) => const MusicScreensaverScreen(),
        transitionsBuilder: (context, anim, secAnim, child) =>
            FadeTransition(opacity: anim, child: child),
        transitionDuration: const Duration(milliseconds: 300),
      ),
    ).then((_) {
      _isScreensaverOpen = false;
      _resetScreensaverIdleTimer();
    });
  }

  double _lastVolumeBeforeMute = 1.0;

  void _openDesktopLyrics() {
    final track = ref.read(currentTrackProvider).value;
    if (track == null) return;
    final tokens = context.tokens;
    showDialog<void>(
      context: context,
      builder: (ctx) => Dialog(
        backgroundColor: tokens.surfaceElevated,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(tokens.radiusCard),
        ),
        insetPadding: const EdgeInsets.symmetric(horizontal: 40, vertical: 30),
        child: SizedBox(
          width: 880,
          height: 660,
          child: ClipRRect(
            borderRadius: BorderRadius.circular(tokens.radiusCard),
            child: LyricsView(
              track: track,
              onClose: () => Navigator.of(ctx).pop(),
            ),
          ),
        ),
      ),
    );
  }

  void _openDesktopQueue() {
    final tokens = context.tokens;
    showModalBottomSheet<void>(
      context: context,
      backgroundColor: tokens.surfaceElevated,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(
          top: Radius.circular(tokens.radiusCard * 2),
        ),
      ),
      builder: (ctx) => const SizedBox(
        height: 520,
        child: QueueBottomSheet(),
      ),
    );
  }

  bool _isTextInputFocused() {
    final primary = FocusManager.instance.primaryFocus;
    final ctx = primary?.context;
    if (ctx == null) return false;
    final w = ctx.widget;
    if (w is EditableText) return true;
    return ctx.findAncestorWidgetOfExactType<EditableText>() != null;
  }

  bool _onGlobalKeyEvent(KeyEvent event) {
    if (event is! KeyDownEvent) return false;
    if (_isTextInputFocused()) return false;
    final key = event.logicalKey;
    final ctrl = HardwareKeyboard.instance.isControlPressed;
    final shift = HardwareKeyboard.instance.isShiftPressed;

    if (key == LogicalKeyboardKey.space && !ctrl) {
      _handleDesktopShortcut(SoftifyShortcutType.playPause);
      return true;
    }
    if (key == LogicalKeyboardKey.keyM && !ctrl) {
      _handleDesktopShortcut(SoftifyShortcutType.toggleMute);
      return true;
    }
    if (key == LogicalKeyboardKey.keyJ && !ctrl) {
      _handleDesktopShortcut(SoftifyShortcutType.skipPrevious);
      return true;
    }
    if (key == LogicalKeyboardKey.keyK && !ctrl) {
      _handleDesktopShortcut(SoftifyShortcutType.skipNext);
      return true;
    }
    if (key == LogicalKeyboardKey.arrowLeft) {
      _handleDesktopShortcut(ctrl
          ? SoftifyShortcutType.skipPrevious
          : (shift ? SoftifyShortcutType.seekBack15 : SoftifyShortcutType.seekBack5));
      return true;
    }
    if (key == LogicalKeyboardKey.arrowRight) {
      _handleDesktopShortcut(ctrl
          ? SoftifyShortcutType.skipNext
          : (shift ? SoftifyShortcutType.seekForward15 : SoftifyShortcutType.seekForward5));
      return true;
    }
    return false;
  }

  @override
  void dispose() {
    HardwareKeyboard.instance.removeHandler(_onGlobalKeyEvent);
    _screensaverIdleTimer?.cancel();
    super.dispose();
  }

  static const int _tabCount = 6;
  final Set<int> _loadedTabs = {0};

  List<Widget> _buildTabScreens() {
    _loadedTabs.add(_currentIndex);
    return [
      const HomeScreen(),
      _loadedTabs.contains(1) ? const SearchScreen() : const SizedBox.shrink(),
      _loadedTabs.contains(2) ? const LibraryScreen() : const SizedBox.shrink(),
      _loadedTabs.contains(3) ? const YoutubePage() : const SizedBox.shrink(),
      _loadedTabs.contains(4) ? const SettingsScreen() : const SizedBox.shrink(),
      _loadedTabs.contains(5) ? const PodcastPage() : const SizedBox.shrink(),
    ];
  }

  @override
  void initState() {
    super.initState();
    HardwareKeyboard.instance.addHandler(_onGlobalKeyEvent);
    ShareIntentService.initialize(
      onReceived: (text) {
        final parsedYt = parseYoutubeLink(text);
        if (parsedYt is! InvalidLink) {
          if (mounted) {
            setState(() {
              _currentIndex = 3; // Switch to YouTube tab
            });
            ref.read(youtubeControllerProvider.notifier).submit(text);
          }
          return;
        }

        final parsedPodcast = parsePodcastLink(text);
        if (parsedPodcast is! InvalidPodcastLink) {
          if (mounted) {
            setState(() {
              _currentIndex = 5; // Switch to Podcasts tab
            });
            ref.read(podcastControllerProvider.notifier).submit(text);
          }
          return;
        }
      },
    );

    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;

      // 1. Mandatory First-Run Terms & Conditions Verification
      final db = ref.read(databaseProvider);
      TermsAndConditionsDialog.showIfNeeded(
        context: context,
        isTermsAccepted: () async {
          final row = await (db.select(db.settings)
                ..where((t) => t.key.equals('terms_accepted')))
              .getSingleOrNull();
          return row?.value == 'true';
        },
        onTermsAccepted: () async {
          await db.into(db.settings).insertOnConflictUpdate(
                const SettingRow(key: 'terms_accepted', value: 'true'),
              );
        },
      );

      // 2. Post-update Changelog Announcement Banner
      _checkUpdateBanner();

      // 3. Automated background update check & prompt
      _checkAutoUpdate();

      // 4. Device Fleet Authentication & Access Sync
      ref.read(deviceControlProvider.notifier).checkStatus();
    });
  }

  @override
  Widget build(BuildContext context) {
    // Synchronize Desktop Discord Rich Presence
    ref.listen(currentTrackProvider, (_, next) {
      final track = next.value;
      final pb = ref.read(playbackStateStreamProvider).value;
      ref.read(discordRpcServiceProvider).updatePresence(
        track: track,
        isPlaying: pb?.playing ?? false,
        position: pb?.position ?? Duration.zero,
      );
    });

    ref.listen(playbackStateStreamProvider, (_, next) {
      final pb = next.value;
      if (pb?.playing == true) {
        _resetScreensaverIdleTimer();
      }
      final track = ref.read(currentTrackProvider).value;
      ref.read(discordRpcServiceProvider).updatePresence(
        track: track,
        isPlaying: pb?.playing ?? false,
        position: pb?.position ?? Duration.zero,
      );
    });

    final deviceState = ref.watch(deviceControlProvider);
    if (deviceState.isBlocked) {
      return const DeviceBlockedScreen();
    }

    final tokens = context.tokens;
    final pendingNotice = deviceState.pendingNotice;

    return AuroraBackground(
      child: FloatingMiniPlayerOverlay(
        child: QuickPresetHudOverlay(
          child: Stack(
            children: [
              LayoutBuilder(
                builder: (context, constraints) {
                  final isDesktop = constraints.maxWidth >= 800;

                  if (isDesktop) {
                    return _buildDesktopLayout(context, tokens);
                  } else {
                    return _buildMobileLayout(context, tokens);
                  }
                },
              ),
              if (pendingNotice != null)
                _buildNoticeBannerModal(context, tokens, pendingNotice),
              if (_showUpdateBanner)
                Positioned(
                  top: 0,
                  left: 0,
                  right: 0,
                  child: SafeArea(
                    child: UpdateNotificationBanner(
                      version: kAppVersion,
                      onReadChangelog: () {
                        _dismissUpdateBanner();
                        UpdateChangelogSheet.show(context, version: kAppVersion);
                      },
                      onDismiss: _dismissUpdateBanner,
                    ),
                  ),
                ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _buildNoticeBannerModal(BuildContext context, AppTokens tokens, AppNotice notice) {
    final accent = tokens.accent;

    final modalBody = Center(
      child: SingleChildScrollView(
        padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 32),
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 480),
          child: Container(
            padding: const EdgeInsets.all(24),
            decoration: BoxDecoration(
              color: tokens.isGlass
                  ? const Color(0xF0151A18)
                  : tokens.surfaceElevated,
              borderRadius: BorderRadius.circular(26),
              border: Border.all(
                color: accent.withValues(alpha: 0.38),
                width: 1.2,
              ),
              boxShadow: [
                const BoxShadow(
                  color: Color(0x99000000),
                  blurRadius: 36,
                  offset: Offset(0, 12),
                ),
                BoxShadow(
                  color: accent.withValues(alpha: 0.15),
                  blurRadius: 24,
                        spreadRadius: -2,
                      ),
                    ],
                  ),
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Row(
                        children: [
                          Container(
                            width: 48,
                            height: 48,
                            decoration: BoxDecoration(
                              gradient: LinearGradient(
                                colors: [
                                  accent.withValues(alpha: 0.28),
                                  accent.withValues(alpha: 0.08),
                                ],
                                begin: Alignment.topLeft,
                                end: Alignment.bottomRight,
                              ),
                              borderRadius: BorderRadius.circular(15),
                              border: Border.all(
                                color: accent.withValues(alpha: 0.4),
                                width: 1,
                              ),
                              boxShadow: [
                                BoxShadow(
                                  color: accent.withValues(alpha: 0.2),
                                  blurRadius: 12,
                                  offset: const Offset(0, 2),
                                ),
                              ],
                            ),
                            child: Icon(
                              Icons.campaign_rounded,
                              color: accent,
                              size: 26,
                            ),
                          ),
                          const SizedBox(width: 14),
                          Expanded(
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Container(
                                  padding: const EdgeInsets.symmetric(
                                    horizontal: 7,
                                    vertical: 2,
                                  ),
                                  decoration: BoxDecoration(
                                    color: accent.withValues(alpha: 0.15),
                                    borderRadius: BorderRadius.circular(6),
                                    border: Border.all(
                                      color: accent.withValues(alpha: 0.3),
                                      width: 0.8,
                                    ),
                                  ),
                                  child: Text(
                                    'ADMINISTRATOR NOTICE',
                                    style: TextStyle(
                                      color: accent,
                                      fontSize: 10,
                                      fontWeight: FontWeight.w800,
                                      letterSpacing: 0.8,
                                    ),
                                  ),
                                ),
                                const SizedBox(height: 4),
                                Text(
                                  notice.title.isNotEmpty ? notice.title : 'Announcement',
                                  style: const TextStyle(
                                    color: Colors.white,
                                    fontSize: 18,
                                    fontWeight: FontWeight.w700,
                                    letterSpacing: -0.2,
                                  ),
                                ),
                              ],
                            ),
                          ),
                          IconButton(
                            icon: Container(
                              width: 32,
                              height: 32,
                              decoration: BoxDecoration(
                                shape: BoxShape.circle,
                                color: Colors.white.withValues(alpha: 0.06),
                              ),
                              child: const Icon(
                                Icons.close_rounded,
                                color: Colors.white60,
                                size: 18,
                              ),
                            ),
                            onPressed: () {
                              ref.read(deviceControlProvider.notifier).dismissPendingNotice();
                            },
                          ),
                        ],
                      ),
                      const SizedBox(height: 18),
                      Container(
                        width: double.infinity,
                        padding: const EdgeInsets.all(16),
                        decoration: BoxDecoration(
                          color: tokens.isGlass
                              ? const Color(0x10FFFFFF)
                              : tokens.card.withValues(alpha: 0.7),
                          borderRadius: BorderRadius.circular(16),
                          border: Border.all(
                            color: Colors.white.withValues(alpha: 0.08),
                            width: 1,
                          ),
                        ),
                        child: Text(
                          notice.message,
                          style: const TextStyle(
                            color: Color(0xFFE2ECE5),
                            fontSize: 14,
                            height: 1.55,
                          ),
                        ),
                      ),
                      const SizedBox(height: 22),
                      BouncingScaleButton(
                        scaleDown: 0.97,
                        onTap: () {
                          HapticFeedback.lightImpact();
                          ref.read(deviceControlProvider.notifier).dismissPendingNotice();
                        },
                        child: Container(
                          width: double.infinity,
                          height: 48,
                          decoration: BoxDecoration(
                            gradient: LinearGradient(
                              colors: [
                                accent,
                                Color.lerp(accent, Colors.white, 0.12) ?? accent,
                              ],
                              begin: Alignment.topLeft,
                              end: Alignment.bottomRight,
                            ),
                            borderRadius: BorderRadius.circular(14),
                            boxShadow: [
                              BoxShadow(
                                color: accent.withValues(alpha: 0.35),
                                blurRadius: 14,
                                offset: const Offset(0, 3),
                              ),
                            ],
                          ),
                          alignment: Alignment.center,
                          child: const Text(
                            'Acknowledge & Continue',
                            style: TextStyle(
                              color: Color(0xFF09140E),
                              fontWeight: FontWeight.w700,
                              fontSize: 14.5,
                              letterSpacing: 0.2,
                            ),
                          ),
                        ),
                      ),
                    ],
                  ),
                ),
              ),
            ),
          );

    return Positioned.fill(
      child: Container(
        color: Colors.black.withValues(alpha: Platform.isLinux ? 0.84 : 0.75),
        child: Platform.isLinux
            ? modalBody
            : BackdropFilter(
                filter: ImageFilter.blur(sigmaX: 18, sigmaY: 18),
                child: modalBody,
              ),
      ),
    );
  }

  void _handleDesktopShortcut(SoftifyShortcutType type) {
    final audioHandler = ref.read(audioHandlerProvider);
    switch (type) {
      case SoftifyShortcutType.playPause:
        final pb = ref.read(playbackStateStreamProvider).value;
        final isPlaying = pb?.playing ?? false;
        if (isPlaying) {
          audioHandler.pause();
        } else {
          audioHandler.play();
        }
        break;
      case SoftifyShortcutType.helpDialog:
        KeyboardShortcutsDialog.show(context);
        break;
      case SoftifyShortcutType.seekBack5:
        final pos = audioHandler.position;
        final target = pos - const Duration(seconds: 5);
        audioHandler.seek(target < Duration.zero ? Duration.zero : target);
        break;
      case SoftifyShortcutType.seekForward5:
        final pos = audioHandler.position;
        audioHandler.seek(pos + const Duration(seconds: 5));
        break;
      case SoftifyShortcutType.seekBack15:
        final pos = audioHandler.position;
        final target = pos - const Duration(seconds: 15);
        audioHandler.seek(target < Duration.zero ? Duration.zero : target);
        break;
      case SoftifyShortcutType.seekForward15:
        final pos = audioHandler.position;
        audioHandler.seek(pos + const Duration(seconds: 15));
        break;
      case SoftifyShortcutType.skipPrevious:
        audioHandler.skipToPrevious();
        break;
      case SoftifyShortcutType.skipNext:
        audioHandler.skipToNext();
        break;
      case SoftifyShortcutType.volumeUp5:
        final currentVol = ref.read(volumeStreamProvider).value ?? 1.0;
        audioHandler.setVolume((currentVol + 0.05).clamp(0.0, 1.0));
        break;
      case SoftifyShortcutType.volumeDown5:
        final currentVol = ref.read(volumeStreamProvider).value ?? 1.0;
        audioHandler.setVolume((currentVol - 0.05).clamp(0.0, 1.0));
        break;
      case SoftifyShortcutType.volumeUp10:
        final currentVol = ref.read(volumeStreamProvider).value ?? 1.0;
        audioHandler.setVolume((currentVol + 0.10).clamp(0.0, 1.0));
        break;
      case SoftifyShortcutType.volumeDown10:
        final currentVol = ref.read(volumeStreamProvider).value ?? 1.0;
        audioHandler.setVolume((currentVol - 0.10).clamp(0.0, 1.0));
        break;
      case SoftifyShortcutType.toggleMute:
        final currentVol = ref.read(volumeStreamProvider).value ?? 1.0;
        if (currentVol > 0.0) {
          _lastVolumeBeforeMute = currentVol;
          audioHandler.setVolume(0.0);
        } else {
          audioHandler.setVolume(_lastVolumeBeforeMute > 0.0 ? _lastVolumeBeforeMute : 0.5);
        }
        break;
      case SoftifyShortcutType.toggleLyrics:
        _openDesktopLyrics();
        break;
      case SoftifyShortcutType.toggleQueue:
        _openDesktopQueue();
        break;
      case SoftifyShortcutType.escape:
        final focus = FocusManager.instance.primaryFocus;
        final isText = focus != null &&
            focus.context != null &&
            (focus.context!.widget is EditableText ||
                focus.context!.findAncestorWidgetOfExactType<EditableText>() != null ||
                focus.context!.findAncestorStateOfType<EditableTextState>() != null);
        if (isText) {
          focus.unfocus();
        } else {
          Navigator.of(context).maybePop();
        }
        break;
      case SoftifyShortcutType.tabHome:
        setState(() => _currentIndex = 0);
        break;
      case SoftifyShortcutType.tabSearch:
        setState(() => _currentIndex = 1);
        break;
      case SoftifyShortcutType.tabLibrary:
        setState(() => _currentIndex = 2);
        break;
      case SoftifyShortcutType.tabYoutube:
        setState(() => _currentIndex = 3);
        break;
      case SoftifyShortcutType.tabSettings:
        setState(() => _currentIndex = 4);
        break;
      case SoftifyShortcutType.tabPodcasts:
        setState(() => _currentIndex = 5);
        break;
      case SoftifyShortcutType.screensaver:
        _launchScreensaver();
        break;
    }
  }

  Widget _buildDesktopLayout(BuildContext context, AppTokens tokens) {
    return Shortcuts(
      shortcuts: const {
        // F1 or ?: Keyboard Shortcuts Cheat Sheet Modal
        SingleActivator(LogicalKeyboardKey.f1): SoftifyIntent(SoftifyShortcutType.helpDialog),
        SingleActivator(LogicalKeyboardKey.slash, shift: true): SoftifyIntent(SoftifyShortcutType.helpDialog),
        SingleActivator(LogicalKeyboardKey.question): SoftifyIntent(SoftifyShortcutType.helpDialog),

        // Playback: Space
        SingleActivator(LogicalKeyboardKey.space): SoftifyIntent(SoftifyShortcutType.playPause),

        // Playback: Left / Right (Seek ±5s)
        SingleActivator(LogicalKeyboardKey.arrowLeft): SoftifyIntent(SoftifyShortcutType.seekBack5),
        SingleActivator(LogicalKeyboardKey.arrowRight): SoftifyIntent(SoftifyShortcutType.seekForward5),

        // Playback: Shift + Left / Right (Seek ±15s)
        SingleActivator(LogicalKeyboardKey.arrowLeft, shift: true): SoftifyIntent(SoftifyShortcutType.seekBack15),
        SingleActivator(LogicalKeyboardKey.arrowRight, shift: true): SoftifyIntent(SoftifyShortcutType.seekForward15),

        // Playback: J / K (Prev / Next Track)
        SingleActivator(LogicalKeyboardKey.keyJ): SoftifyIntent(SoftifyShortcutType.skipPrevious),
        SingleActivator(LogicalKeyboardKey.keyK): SoftifyIntent(SoftifyShortcutType.skipNext),

        // Ctrl + Left / Right (Prev / Next Track)
        SingleActivator(LogicalKeyboardKey.arrowLeft, control: true): SoftifyIntent(SoftifyShortcutType.skipPrevious),
        SingleActivator(LogicalKeyboardKey.arrowRight, control: true): SoftifyIntent(SoftifyShortcutType.skipNext),

        // Volume: Up / Down (Volume ±5%)
        SingleActivator(LogicalKeyboardKey.arrowUp): SoftifyIntent(SoftifyShortcutType.volumeUp5),
        SingleActivator(LogicalKeyboardKey.arrowDown): SoftifyIntent(SoftifyShortcutType.volumeDown5),

        // Volume: Ctrl + Up / Down (Volume ±10%)
        SingleActivator(LogicalKeyboardKey.arrowUp, control: true): SoftifyIntent(SoftifyShortcutType.volumeUp10),
        SingleActivator(LogicalKeyboardKey.arrowDown, control: true): SoftifyIntent(SoftifyShortcutType.volumeDown10),

        // Volume: M (Mute / Unmute)
        SingleActivator(LogicalKeyboardKey.keyM): SoftifyIntent(SoftifyShortcutType.toggleMute),

        // Navigation: L (Lyrics)
        SingleActivator(LogicalKeyboardKey.keyL): SoftifyIntent(SoftifyShortcutType.toggleLyrics),

        // Navigation: Q (Queue)
        SingleActivator(LogicalKeyboardKey.keyQ): SoftifyIntent(SoftifyShortcutType.toggleQueue),

        // Navigation: Escape (Close / Unfocus)
        SingleActivator(LogicalKeyboardKey.escape): SoftifyIntent(SoftifyShortcutType.escape, allowInTextInput: true),

        // Tab Navigation: Ctrl + S / F / H / L / Y / Comma / P
        SingleActivator(LogicalKeyboardKey.keyS, control: true): SoftifyIntent(SoftifyShortcutType.tabSearch),
        SingleActivator(LogicalKeyboardKey.keyF, control: true): SoftifyIntent(SoftifyShortcutType.tabSearch),
        SingleActivator(LogicalKeyboardKey.keyH, control: true): SoftifyIntent(SoftifyShortcutType.tabHome),
        SingleActivator(LogicalKeyboardKey.keyL, control: true): SoftifyIntent(SoftifyShortcutType.tabLibrary),
        SingleActivator(LogicalKeyboardKey.keyY, control: true): SoftifyIntent(SoftifyShortcutType.tabYoutube),
        SingleActivator(LogicalKeyboardKey.comma, control: true): SoftifyIntent(SoftifyShortcutType.tabSettings),
        SingleActivator(LogicalKeyboardKey.keyP, control: true): SoftifyIntent(SoftifyShortcutType.tabPodcasts),

        // F11: Ambient Music Screensaver
        SingleActivator(LogicalKeyboardKey.f11): SoftifyIntent(SoftifyShortcutType.screensaver),
      },
      child: Actions(
        actions: {
          SoftifyIntent: SoftifyAction((type) => _handleDesktopShortcut(type)),
        },
        child: Focus(
          autofocus: true,
          child: Listener(
            behavior: HitTestBehavior.translucent,
            onPointerHover: (_) => _resetScreensaverIdleTimerThrottled(),
            onPointerDown: (_) => _resetScreensaverIdleTimerThrottled(),
            child: Scaffold(
              backgroundColor:
                  tokens.isGlass ? Colors.transparent : tokens.background,
            body: Row(
              children: [
              // 1. Persistent Desktop Sidebar (256px) with isolated paint layer
              RepaintBoundary(
                child: DesktopSidebar(
                  currentIndex: _currentIndex,
                  onSelectTab: (index) {
                    setState(() {
                      _currentIndex = index;
                    });
                  },
                ),
              ),

              // 2. Main Content Viewport & Bottom Playback Bar
              Expanded(
                child: Column(
                  children: [
                    // Persistent Desktop Top Header (Stitch Design)
                    RepaintBoundary(
                      child: _buildDesktopTopHeader(context, tokens),
                    ),

                    // Main Viewport isolated paint layer
                    Expanded(
                      child: RepaintBoundary(
                        child: IndexedStack(
                          index: _currentIndex,
                          children: _buildTabScreens(),
                        ),
                      ),
                    ),

                    // Persistent Desktop Bottom Player Bar isolated paint layer
                    const RepaintBoundary(
                      child: DesktopPlayerBar(),
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    ),
    ),
    );
  }

  Widget _buildDesktopTopHeader(BuildContext context, AppTokens tokens) {
    String userName = 'My Account';
    try {
      final name = ref.watch(userNameProvider);
      if (name != null && name.trim().isNotEmpty) {
        userName = name.trim();
      }
    } catch (_) {}

    return Container(
      height: 52,
      padding: const EdgeInsets.symmetric(horizontal: 20),
      color: tokens.isGlass ? Colors.transparent : tokens.background,
      child: Row(
        children: [
          // Navigation Chevrons
          Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              _buildHeaderCircleButton(
                icon: Icons.chevron_left_rounded,
                tooltip: 'Back',
                onTap: () {
                  if (_currentIndex > 0) {
                    setState(() => _currentIndex--);
                  }
                },
              ),
              const SizedBox(width: 6),
              _buildHeaderCircleButton(
                icon: Icons.chevron_right_rounded,
                tooltip: 'Forward',
                onTap: () {
                  if (_currentIndex < _tabCount - 1) {
                    setState(() => _currentIndex++);
                  }
                },
              ),
            ],
          ),
          const SizedBox(width: 16),

          // Search Bar Pill
          MouseRegion(
            cursor: SystemMouseCursors.click,
            child: GestureDetector(
              onTap: () => setState(() => _currentIndex = 1),
              child: Container(
                width: 320,
                height: 36,
                padding: const EdgeInsets.symmetric(horizontal: 12),
                decoration: BoxDecoration(
                  color: tokens.card, // #181818
                  borderRadius: BorderRadius.circular(tokens.radiusPill),
                ),
                child: Row(
                  children: [
                    Icon(
                      Icons.search_rounded,
                      size: 18,
                      color: tokens.textSecondary,
                    ),
                    const SizedBox(width: 8),
                    Expanded(
                      child: Text(
                        'What do you want to play?',
                        overflow: TextOverflow.ellipsis,
                        style: TextStyle(
                          fontFamily: AppTheme.fontUi,
                          fontSize: 13,
                          fontWeight: FontWeight.w400,
                          color: tokens.textSecondary,
                        ),
                      ),
                    ),
                    Container(
                      padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
                      decoration: BoxDecoration(
                        color: tokens.cardHover,
                        borderRadius: BorderRadius.circular(4),
                      ),
                      child: Text(
                        'Ctrl+K',
                        style: TextStyle(
                          fontSize: 12, // Strict 12px min floor
                          fontFamily: AppTheme.fontUi,
                          fontWeight: FontWeight.w600,
                          color: tokens.textSecondary,
                        ),
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ),

          const Spacer(),

          // Right Actions
          _buildHeaderCircleButton(
            icon: Icons.tune_rounded,
            tooltip: 'Equalizer & Audio DSP',
            onTap: () {
              Navigator.of(context).push(
                MaterialPageRoute(
                  builder: (_) => const EqualizerScreen(),
                ),
              );
            },
          ),
          const SizedBox(width: 8),
          _buildHeaderCircleButton(
            icon: Icons.settings_outlined,
            tooltip: 'Settings',
            onTap: () => setState(() => _currentIndex = 4),
          ),
          const SizedBox(width: 14),

          // User Profile Pill
          Container(
            height: 32,
            padding: const EdgeInsets.only(left: 4, right: 10),
            decoration: BoxDecoration(
              color: tokens.card,
              borderRadius: BorderRadius.circular(tokens.radiusPill),
            ),
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                Container(
                  width: 24,
                  height: 24,
                  decoration: const BoxDecoration(
                    shape: BoxShape.circle,
                    color: AppTheme.accent,
                  ),
                  child: Center(
                    child: Text(
                      userName.isNotEmpty ? userName[0].toUpperCase() : 'U',
                      style: const TextStyle(
                        fontFamily: AppTheme.fontUi,
                        fontSize: 12,
                        fontWeight: FontWeight.w700,
                        color: Colors.black,
                      ),
                    ),
                  ),
                ),
                const SizedBox(width: 8),
                Text(
                  userName,
                  style: const TextStyle(
                    fontFamily: AppTheme.fontUi,
                    fontSize: 12,
                    fontWeight: FontWeight.w600,
                    color: AppTheme.textPrimary,
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildHeaderCircleButton({
    required IconData icon,
    required VoidCallback onTap,
    String? tooltip,
  }) {
    return MouseRegion(
      cursor: SystemMouseCursors.click,
      child: InkWell(
        borderRadius: BorderRadius.circular(20),
        onTap: onTap,
        child: Tooltip(
          message: tooltip ?? '',
          child: Container(
            width: 32,
            height: 32,
            decoration: BoxDecoration(
              shape: BoxShape.circle,
              color: const Color(0xFF1F1F23),
              border: Border.all(
                color: const Color(0xFF292A2D),
                width: 0.8,
              ),
            ),
            child: Icon(
              icon,
              size: 17,
              color: const Color(0xFFBBCABF),
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildMobileLayout(BuildContext context, AppTokens tokens) {
    return Scaffold(
      backgroundColor: tokens.isGlass ? Colors.transparent : tokens.background,
      body: Stack(
        children: [
          // Current Tab Page (IndexedStack preserves state for all tabs)
          IndexedStack(
            index: _currentIndex,
            children: _buildTabScreens(),
          ),

          // Floating MiniPlayer docked cleanly above SlimBottomNavBar
          Positioned(
            left: 0,
            right: 0,
            bottom: 0,
            child: SafeArea(
              top: false,
              bottom: true,
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  const MiniPlayer(),
                  SlimBottomNavBar(
                    currentIndex: _currentIndex > 2 ? 0 : _currentIndex,
                    onTap: (index) {
                      setState(() {
                        _currentIndex = index;
                      });
                    },
                    items: const [
                      SlimNavItem(
                        icon: Icons.home_outlined,
                        activeIcon: Icons.home_rounded,
                        label: 'Home',
                      ),
                      SlimNavItem(
                        icon: Icons.search_rounded,
                        activeIcon: Icons.search_rounded,
                        label: 'Search',
                      ),
                      SlimNavItem(
                        icon: Icons.library_music_outlined,
                        activeIcon: Icons.library_music_rounded,
                        label: 'Library',
                      ),
                    ],
                  ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }

  Future<void> _checkAutoUpdate() async {
    await Future.delayed(const Duration(milliseconds: 2500));
    if (!mounted) return;

    try {
      final currentVersion = ref.read(currentAppVersionProvider);
      final checker = ref.read(updateCheckerProvider);
      final release = await checker.checkForUpdate(currentVersion);
      if (release == null || !mounted) return;
      if (_sessionNotifiedUpdateTag == release.tagName) return;
      _sessionNotifiedUpdateTag = release.tagName;

      if (!context.mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          duration: const Duration(seconds: 12),
          behavior: SnackBarBehavior.floating,
          backgroundColor: const Color(0xFF141915),
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(12),
            side: const BorderSide(color: Color(0x334EDEA3)),
          ),
          content: Row(
            children: [
              const Icon(Icons.system_update_rounded, color: Color(0xFF4EDEA3), size: 20),
              const SizedBox(width: 12),
              Expanded(
                child: Text(
                  'Update ${release.tagName} available',
                  style: const TextStyle(
                    color: Colors.white,
                    fontWeight: FontWeight.w600,
                    fontSize: 13,
                  ),
                ),
              ),
            ],
          ),
          action: SnackBarAction(
            label: 'Install',
            textColor: const Color(0xFF4EDEA3),
            onPressed: () => _installUpdate(release),
          ),
        ),
      );
    } catch (_) {}
  }

  Future<void> _installUpdate(AppReleaseInfo release) async {
    if (!mounted) return;
    final scaffoldMessenger = ScaffoldMessenger.of(context);

    scaffoldMessenger.showSnackBar(
      SnackBar(
        duration: const Duration(seconds: 4),
        behavior: SnackBarBehavior.floating,
        backgroundColor: const Color(0xFF141915),
        content: Row(
          children: [
            const SizedBox(
              width: 16,
              height: 16,
              child: CircularProgressIndicator(
                strokeWidth: 2,
                valueColor: AlwaysStoppedAnimation<Color>(Color(0xFF4EDEA3)),
              ),
            ),
            const SizedBox(width: 12),
            Text(
              'Downloading ${release.tagName}...',
              style: const TextStyle(color: Colors.white, fontSize: 13),
            ),
          ],
        ),
      ),
    );

    try {
      final checker = ref.read(updateCheckerProvider);
      await checker.downloadAndInstallUpdate(release);
    } catch (e) {
      if (!mounted) return;
      scaffoldMessenger.showSnackBar(
        SnackBar(
          behavior: SnackBarBehavior.floating,
          backgroundColor: Colors.red.shade900,
          content: Text('Update failed: $e', style: const TextStyle(color: Colors.white)),
        ),
      );
    }
  }
}

class SoftifyIntent extends Intent {
  final SoftifyShortcutType type;
  final bool allowInTextInput;
  const SoftifyIntent(this.type, {this.allowInTextInput = false});
}

enum SoftifyShortcutType {
  playPause,
  seekBack5,
  seekForward5,
  seekBack15,
  seekForward15,
  skipPrevious,
  skipNext,
  volumeUp5,
  volumeDown5,
  volumeUp10,
  volumeDown10,
  toggleMute,
  toggleLyrics,
  toggleQueue,
  helpDialog,
  screensaver,
  tabHome,
  tabSearch,
  tabLibrary,
  tabYoutube,
  tabSettings,
  tabPodcasts,
  escape,
}

class SoftifyAction extends Action<SoftifyIntent> {
  final void Function(SoftifyShortcutType type) onExecute;
  SoftifyAction(this.onExecute);

  @override
  bool isEnabled(SoftifyIntent intent) {
    if (intent.allowInTextInput) return true;
    final focus = FocusManager.instance.primaryFocus;
    if (focus == null || focus.context == null) return true;
    final ctx = focus.context!;
    if (ctx.widget is EditableText) return false;
    if (ctx.findAncestorWidgetOfExactType<EditableText>() != null) return false;
    if (ctx.findAncestorStateOfType<EditableTextState>() != null) return false;
    return true;
  }

  @override
  Object? invoke(SoftifyIntent intent) {
    onExecute(intent.type);
    return null;
  }
}

class PlayPauseIntent extends Intent {
  const PlayPauseIntent();
}

class PlayPauseAction extends Action<PlayPauseIntent> {
  final VoidCallback onToggle;
  PlayPauseAction(this.onToggle);

  @override
  bool isEnabled(PlayPauseIntent intent) {
    final focus = FocusManager.instance.primaryFocus;
    if (focus == null || focus.context == null) return true;
    final ctx = focus.context!;
    if (ctx.widget is EditableText) return false;
    if (ctx.findAncestorWidgetOfExactType<EditableText>() != null) return false;
    if (ctx.findAncestorStateOfType<EditableTextState>() != null) return false;
    return true;
  }

  @override
  Object? invoke(PlayPauseIntent intent) {
    onToggle();
    return null;
  }
}
