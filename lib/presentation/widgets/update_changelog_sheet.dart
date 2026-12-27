import 'dart:ui';
import 'package:flutter/material.dart';

import '../theme/app_theme.dart';
import 'shared/perf_blur.dart';

/// Consumer-friendly update changelog modal sheet.
/// Explains new features and enhancements in simple, easy-to-understand language
/// while using Apple Music / Liquid Glass aesthetics.
class UpdateChangelogSheet extends StatelessWidget {
  final String version;
  final String? releaseNotes;

  const UpdateChangelogSheet({
    super.key,
    this.version = '5.0.0-pre.1',
    this.releaseNotes,
  });

  /// Displays the changelog modal sheet for a specific [version].
  static Future<void> show(
    BuildContext context, {
    String version = '5.0.0-pre.1',
    String? releaseNotes,
  }) {
    return showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      backgroundColor: Colors.transparent,
      barrierColor: Colors.black.withValues(alpha: 0.75),
      builder: (ctx) => UpdateChangelogSheet(
        version: version,
        releaseNotes: releaseNotes,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final tokens = context.tokens;
    final accent = tokens.accent;
    final mediaQuery = MediaQuery.of(context);
    final maxHeight = mediaQuery.size.height * 0.88;

    return Center(
      child: ConstrainedBox(
        constraints: BoxConstraints(
          maxWidth: 640,
          maxHeight: maxHeight,
        ),
        child: Container(
          decoration: BoxDecoration(
            color: tokens.isGlass ? const Color(0xE8121614) : tokens.card,
            borderRadius: const BorderRadius.vertical(top: Radius.circular(28)),
            border: Border.all(
              color: tokens.isGlass ? accent.withValues(alpha: 0.35) : const Color(0x22FFFFFF),
              width: 1,
            ),
            boxShadow: [
              const BoxShadow(
                color: Color(0x66000000),
                blurRadius: 28,
                offset: Offset(0, -6),
              ),
              BoxShadow(
                color: accent.withValues(alpha: 0.12),
                blurRadius: 20,
                spreadRadius: -4,
              ),
            ],
          ),
          child: ClipRRect(
            borderRadius: const BorderRadius.vertical(top: Radius.circular(28)),
            child: PerfBackdropBlur(
              sigmaX: 20,
              sigmaY: 20,
              child: SafeArea(
                top: false,
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    // Top Drag Pill
                    const SizedBox(height: 12),
                    Center(
                      child: Container(
                        width: 44,
                        height: 4,
                        decoration: BoxDecoration(
                          color: Colors.white.withValues(alpha: 0.25),
                          borderRadius: BorderRadius.circular(2),
                        ),
                      ),
                    ),
                    const SizedBox(height: 16),

                    // Header Section
                    Padding(
                      padding: const EdgeInsets.symmetric(horizontal: 24),
                      child: Row(
                        children: [
                          Container(
                            width: 48,
                            height: 48,
                            decoration: BoxDecoration(
                              gradient: LinearGradient(
                                colors: [
                                  accent,
                                  Color.lerp(accent, const Color(0xFF00E676), 0.4) ?? accent,
                                ],
                                begin: Alignment.topLeft,
                                end: Alignment.bottomRight,
                              ),
                              borderRadius: BorderRadius.circular(14),
                              boxShadow: [
                                BoxShadow(
                                  color: accent.withValues(alpha: 0.35),
                                  blurRadius: 14,
                                  offset: const Offset(0, 4),
                                ),
                              ],
                            ),
                            child: const Icon(
                              Icons.auto_awesome_rounded,
                              color: Color(0xFF0A120E),
                              size: 26,
                            ),
                          ),
                          const SizedBox(width: 16),
                          Expanded(
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Row(
                                  children: [
                                    const Text(
                                      'What\'s New',
                                      style: TextStyle(
                                        color: Colors.white,
                                        fontWeight: FontWeight.w800,
                                        fontSize: 20,
                                        letterSpacing: -0.3,
                                      ),
                                    ),
                                    const SizedBox(width: 8),
                                    Container(
                                      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 2),
                                      decoration: BoxDecoration(
                                        color: accent.withValues(alpha: 0.2),
                                        borderRadius: BorderRadius.circular(8),
                                        border: Border.all(
                                          color: accent.withValues(alpha: 0.45),
                                          width: 0.8,
                                        ),
                                      ),
                                      child: Text(
                                        'v$version',
                                        style: TextStyle(
                                          color: accent,
                                          fontSize: 11,
                                          fontWeight: FontWeight.w700,
                                        ),
                                      ),
                                    ),
                                  ],
                                ),
                                const SizedBox(height: 2),
                                Text(
                                  releaseNotes != null && releaseNotes!.trim().isNotEmpty
                                      ? 'Update notes fetched from GitHub Release'
                                      : _subtitleForVersion(version),
                                  style: TextStyle(
                                    color: tokens.textSecondary,
                                    fontSize: 12.5,
                                  ),
                                ),
                              ],
                            ),
                          ),
                          IconButton(
                            icon: const Icon(Icons.close_rounded, color: Colors.white70),
                            onPressed: () => Navigator.of(context).pop(),
                            tooltip: 'Close',
                          ),
                        ],
                      ),
                    ),

                    const SizedBox(height: 14),
                    const Divider(color: Color(0x1FFFFFFF), height: 1),

                    // Scrollable Items List (per-version dynamic notes + curated highlights)
                    Flexible(
                      child: ListView(
                        shrinkWrap: true,
                        padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 14),
                        children: [
                          if (releaseNotes != null && releaseNotes!.trim().isNotEmpty)
                            _buildReleaseNotesCard(releaseNotes!.trim(), accent),
                          ..._cardsForVersion(context, version),
                        ],
                      ),
                    ),

                    // Bottom Dismiss Button
                    Padding(
                      padding: const EdgeInsets.fromLTRB(20, 8, 20, 16),
                      child: SizedBox(
                        width: double.infinity,
                        height: 48,
                        child: ElevatedButton(
                          style: ElevatedButton.styleFrom(
                            backgroundColor: accent,
                            foregroundColor: const Color(0xFF09140E),
                            elevation: 0,
                            shape: RoundedRectangleBorder(
                              borderRadius: BorderRadius.circular(16),
                            ),
                          ),
                          onPressed: () => Navigator.of(context).pop(),
                          child: const Text(
                            'Got It, Let\'s Play!',
                            style: TextStyle(
                              fontSize: 15,
                              fontWeight: FontWeight.w700,
                              letterSpacing: 0.2,
                            ),
                          ),
                        ),
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }

  static String _subtitleForVersion(String version) {
    if (version.startsWith('5.')) {
      return 'Spatial Audio DSP, Shorebird OTA, Linux Auto-Update & Resume Fix';
    }
    return 'Spotify account sync, pure studio audio & high-res art';
  }

  Widget _buildReleaseNotesCard(String notes, Color accent) {
    final lines = notes
        .split('\n')
        .map((l) => l.trim())
        .where((l) => l.isNotEmpty)
        .toList();
    return Container(
      margin: const EdgeInsets.only(bottom: 14),
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: accent.withValues(alpha: 0.10),
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: accent.withValues(alpha: 0.30), width: 0.9),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            'Release Highlights',
            style: TextStyle(
              color: accent,
              fontSize: 12,
              fontWeight: FontWeight.w800,
              letterSpacing: 0.3,
            ),
          ),
          const SizedBox(height: 8),
          for (final line in lines)
            Padding(
              padding: const EdgeInsets.only(bottom: 4),
              child: Text(
                line.startsWith('-') || line.startsWith('*')
                    ? '• ${line.substring(1).trim()}'
                    : line,
                style: const TextStyle(
                  color: Color(0xFFE5ECE8),
                  fontSize: 12.5,
                  height: 1.4,
                ),
              ),
            ),
        ],
      ),
    );
  }

  List<Widget> _cardsForVersion(BuildContext context, String version) {
    if (version.startsWith('5.')) {
      return [
        _buildChangelogCard(
          context: context,
          icon: Icons.surround_sound_rounded,
          iconColor: const Color(0xFF40C4FF),
          title: 'Reverb, 8D, Dolby Atmos, 3D Spatial & Mono DSP',
          description:
              'Real-time tear-free audio engine with Reverb placed before 8D panning so echoes orbit around your head, 3D widening, Atmos-style surround tone, Mono downmix, and built-in peak limiter.',
          badge: 'Spatial DSP',
        ),
        _buildChangelogCard(
          context: context,
          icon: Icons.auto_awesome_motion_rounded,
          iconColor: const Color(0xFF69F0AE),
          title: 'Automix & Resume Playback Fix',
          description:
              'Seamless crossfade/automix transitions and persistent playback position across restarts for both streamed and offline tracks.',
          badge: 'Playback',
        ),
        _buildChangelogCard(
          context: context,
          icon: Icons.system_update_rounded,
          iconColor: const Color(0xFFFFB74D),
          title: 'Shorebird OTA + Smart Linux/Android Updater',
          description:
              'Instant Dart OTA patches on Android via Shorebird, automatic detection of newly uploaded APKs/tarballs on the same release tag, Linux self-update, and per-version update logs.',
          badge: 'Updater',
        ),
        _buildChangelogCard(
          context: context,
          icon: Icons.cleaning_services_rounded,
          iconColor: const Color(0xFFFF7043),
          title: 'Cleaner Interface (QoL Hub Removed)',
          description:
              'Removed broken QoL Features Hub clutter across Settings, sidebar, and player bar so controls stay focused and responsive.',
          badge: 'UI Polish',
        ),
      ];
    }
    return [
      _buildChangelogCard(
        context: context,
        icon: Icons.memory_rounded,
        iconColor: const Color(0xFFFF7043),
        title: 'Native Rust Core Engine',
        description:
            'High-performance native Rust helper crate via C FFI for crypto, scanning, and DSP.',
        badge: 'Rust Backend',
      ),
      _buildChangelogCard(
        context: context,
        icon: Icons.sync_alt_rounded,
        iconColor: const Color(0xFF1DB954),
        title: 'Spotify Library & Playlists Import',
        description:
            'Connect your Spotify account to view and import your Liked Songs and personal playlists.',
        badge: 'Spotify Sync',
      ),
      _buildChangelogCard(
        context: context,
        icon: Icons.subtitles_rounded,
        iconColor: const Color(0xFFFFB74D),
        title: 'Kinetic Synced Lyrics',
        description:
            'Synchronized karaoke lyrics with multi-catalog fallback.',
        badge: 'Lyrics',
      ),
    ];
  }

  Widget _buildChangelogCard({
    required BuildContext context,
    required IconData icon,
    required Color iconColor,
    required String title,
    required String description,
    required String badge,
  }) {
    return Container(
      margin: const EdgeInsets.only(bottom: 12),
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: const Color(0x0FFFFFFF),
        borderRadius: BorderRadius.circular(16),
        border: Border.all(
          color: const Color(0x14FFFFFF),
          width: 0.8,
        ),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Container(
            width: 38,
            height: 38,
            decoration: BoxDecoration(
              color: iconColor.withValues(alpha: 0.16),
              borderRadius: BorderRadius.circular(10),
            ),
            child: Icon(
              icon,
              color: iconColor,
              size: 20,
            ),
          ),
          const SizedBox(width: 14),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Row(
                  children: [
                    Expanded(
                      child: Text(
                        title,
                        style: const TextStyle(
                          color: Colors.white,
                          fontSize: 14,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                    ),
                    Container(
                      padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
                      decoration: BoxDecoration(
                        color: iconColor.withValues(alpha: 0.15),
                        borderRadius: BorderRadius.circular(6),
                      ),
                      child: Text(
                        badge,
                        style: TextStyle(
                          color: iconColor,
                          fontSize: 10,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 4),
                Text(
                  description,
                  style: const TextStyle(
                    color: Color(0xFFBAC5BE),
                    fontSize: 12.5,
                    height: 1.35,
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}
