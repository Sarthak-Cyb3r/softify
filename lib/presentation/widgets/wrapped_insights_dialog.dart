// ignore_for_file: deprecated_member_use

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../data/services/smart_playlists_service.dart';
import '../providers/player_providers.dart';
import '../providers/shelf_providers.dart';
import '../theme/app_theme.dart';
import 'shared/app_network_image.dart';

/// Full-featured, interactive Softify Wrapped & On-Device Insights modal.
class WrappedInsightsDialog extends ConsumerStatefulWidget {
  const WrappedInsightsDialog({super.key});

  static Future<void> show(BuildContext context) {
    final tokens = context.tokens;
    final isDesktop = MediaQuery.of(context).size.width >= 700;

    if (isDesktop) {
      return showDialog<void>(
        context: context,
        builder: (_) => const Dialog(
          backgroundColor: Colors.transparent,
          insetPadding: EdgeInsets.symmetric(horizontal: 40, vertical: 24),
          child: WrappedInsightsDialog(),
        ),
      );
    } else {
      return showModalBottomSheet<void>(
        context: context,
        isScrollControlled: true,
        backgroundColor: tokens.background,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.vertical(top: Radius.circular(tokens.radiusCard)),
        ),
        builder: (_) => const WrappedInsightsDialog(),
      );
    }
  }

  @override
  ConsumerState<WrappedInsightsDialog> createState() => _WrappedInsightsDialogState();
}

class _WrappedInsightsDialogState extends ConsumerState<WrappedInsightsDialog>
    with SingleTickerProviderStateMixin {
  late TabController _tabController;

  @override
  void initState() {
    super.initState();
    _tabController = TabController(length: 5, vsync: this);
  }

  @override
  void dispose() {
    _tabController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final tokens = context.tokens;
    final isDesktop = MediaQuery.of(context).size.width >= 700;
    final insightsAsync = ref.watch(listeningInsightsProvider);
    final activeTimeframe = ref.watch(listeningInsightsTimeframeProvider);

    return Container(
      width: isDesktop ? 680 : double.infinity,
      constraints: BoxConstraints(
        maxHeight: MediaQuery.of(context).size.height * 0.88,
      ),
      decoration: BoxDecoration(
        color: tokens.card,
        borderRadius: BorderRadius.circular(isDesktop ? tokens.radiusCard : 0),
      ),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          // Drag handle for mobile
          if (!isDesktop) ...[
            const SizedBox(height: 12),
            Center(
              child: Container(
                width: 38,
                height: 4,
                decoration: BoxDecoration(
                  color: tokens.surfaceHighlight,
                  borderRadius: BorderRadius.circular(2),
                ),
              ),
            ),
          ],

          // Top Header & Title Bar
          Padding(
            padding: const EdgeInsets.fromLTRB(20, 16, 16, 8),
            child: Row(
              children: [
                Container(
                  padding: const EdgeInsets.all(7),
                  decoration: BoxDecoration(
                    color: tokens.accent.withValues(alpha: 0.15),
                    shape: BoxShape.circle,
                  ),
                  child: Icon(
                    Icons.auto_awesome_rounded,
                    color: tokens.accent,
                    size: 18,
                  ),
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Text(
                        'Softify Wrapped & Insights',
                        style: TextStyle(
                          fontFamily: AppTheme.fontDisplay,
                          color: tokens.textPrimary,
                          fontSize: 17,
                          fontWeight: FontWeight.w700,
                          letterSpacing: -0.3,
                        ),
                      ),
                      const SizedBox(height: 2),
                      Text(
                        '100% on-device telemetry • Zero central tracking',
                        style: TextStyle(
                          color: tokens.textSecondary,
                          fontSize: 12,
                        ),
                      ),
                    ],
                  ),
                ),
                IconButton(
                  icon: const Icon(Icons.close_rounded, size: 20),
                  color: tokens.textSecondary,
                  tooltip: 'Close',
                  onPressed: () => Navigator.of(context).pop(),
                ),
              ],
            ),
          ),

          // Timeframe Selector Chips
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 6),
            child: Row(
              children: [
                for (final tf in InsightsTimeframe.values) ...[
                  GestureDetector(
                    onTap: () {
                      ref.read(listeningInsightsTimeframeProvider.notifier).state = tf;
                    },
                    child: AnimatedContainer(
                      duration: const Duration(milliseconds: 180),
                      padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 6),
                      decoration: BoxDecoration(
                        color: activeTimeframe == tf
                            ? tokens.accent
                            : tokens.surfaceElevated,
                        borderRadius: BorderRadius.circular(tokens.radiusPill),
                      ),
                      child: Text(
                        tf.label,
                        style: TextStyle(
                          fontSize: 12,
                          fontWeight: activeTimeframe == tf ? FontWeight.w700 : FontWeight.w500,
                          color: activeTimeframe == tf
                              ? Colors.black
                              : tokens.textSecondary,
                        ),
                      ),
                    ),
                  ),
                  const SizedBox(width: 8),
                ],
              ],
            ),
          ),

          const SizedBox(height: 6),

          // Segmented Navigation Tabs
          Container(
            margin: const EdgeInsets.symmetric(horizontal: 20),
            decoration: BoxDecoration(
              color: tokens.background,
              borderRadius: BorderRadius.circular(tokens.radiusPill),
            ),
            child: TabBar(
              controller: _tabController,
              isScrollable: true,
              tabAlignment: TabAlignment.start,
              indicatorSize: TabBarIndicatorSize.tab,
              dividerColor: Colors.transparent,
              indicator: BoxDecoration(
                color: tokens.surfaceElevated,
                borderRadius: BorderRadius.circular(tokens.radiusPill),
              ),
              labelColor: tokens.accent,
              unselectedLabelColor: tokens.textSecondary,
              labelStyle: const TextStyle(fontSize: 12, fontWeight: FontWeight.w700),
              unselectedLabelStyle: const TextStyle(fontSize: 12, fontWeight: FontWeight.w500),
              padding: const EdgeInsets.all(3),
              tabs: const [
                Tab(text: 'Overview'),
                Tab(text: 'Top Songs'),
                Tab(text: 'Top Artists'),
                Tab(text: 'Rhythm & Clock'),
                Tab(text: 'Share Card'),
              ],
            ),
          ),

          const SizedBox(height: 10),

          // Tab Content
          Expanded(
            child: insightsAsync.when(
              loading: () => Center(
                child: Padding(
                  padding: const EdgeInsets.all(40),
                  child: CircularProgressIndicator(color: tokens.accent, strokeWidth: 2.5),
                ),
              ),
              error: (err, _) => Center(
                child: Text(
                  'Failed to load insights: $err',
                  style: TextStyle(color: tokens.textSecondary, fontSize: 13),
                ),
              ),
              data: (data) => TabBarView(
                controller: _tabController,
                children: [
                  _buildOverviewTab(context, data),
                  _buildTopSongsTab(context, data),
                  _buildTopArtistsTab(context, data),
                  _buildRhythmTab(context, data),
                  _buildShareCardTab(context, data),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }

  // ==========================================
  // TAB 1: OVERVIEW & BENTO METRICS
  // ==========================================
  Widget _buildOverviewTab(BuildContext context, ListeningInsights data) {
    final tokens = context.tokens;
    final hours = (data.totalListeningTime.inMinutes / 60).toStringAsFixed(1);
    final completionPct = (data.completionRate * 100).toStringAsFixed(0);

    return ListView(
      padding: const EdgeInsets.fromLTRB(20, 8, 20, 24),
      children: [
        // Archetype Persona Hero Card
        Container(
          padding: const EdgeInsets.all(16),
          decoration: BoxDecoration(
            color: tokens.surfaceElevated,
            borderRadius: BorderRadius.circular(tokens.radiusCard),
          ),
          child: Row(
            children: [
              Container(
                width: 48,
                height: 48,
                decoration: BoxDecoration(
                  color: tokens.card,
                  borderRadius: BorderRadius.circular(tokens.radiusCard),
                ),
                child: Center(
                  child: Text(
                    data.archetype.emoji,
                    style: const TextStyle(fontSize: 24),
                  ),
                ),
              ),
              const SizedBox(width: 14),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      children: [
                        Container(
                          padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
                          decoration: BoxDecoration(
                            color: tokens.accent.withValues(alpha: 0.15),
                            borderRadius: BorderRadius.circular(tokens.radiusPill),
                          ),
                          child: Text(
                            'LISTENING ARCHETYPE',
                            style: TextStyle(
                              fontSize: 12,
                              fontWeight: FontWeight.w800,
                              color: tokens.accent,
                              letterSpacing: 0.8,
                            ),
                          ),
                        ),
                      ],
                    ),
                    const SizedBox(height: 6),
                    Text(
                      data.archetype.title,
                      style: AppTheme.editorial(
                        fontSize: 22,
                        color: tokens.textPrimary,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                    const SizedBox(height: 2),
                    Text(
                      data.archetype.description,
                      style: TextStyle(
                        fontSize: 12,
                        color: tokens.textSecondary,
                        height: 1.3,
                      ),
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),

        const SizedBox(height: 14),

        // 4-Cell Bento Grid
        Row(
          children: [
            Expanded(
              child: _buildBentoCard(
                tokens: tokens,
                icon: Icons.timer_outlined,
                iconColor: tokens.accent,
                title: 'Total Listened',
                value: '$hours hrs',
                caption: '${data.totalListeningTime.inMinutes} minutes logged',
              ),
            ),
            const SizedBox(width: 10),
            Expanded(
              child: _buildBentoCard(
                tokens: tokens,
                icon: Icons.graphic_eq_rounded,
                iconColor: const Color(0xFF38BDF8),
                title: 'Songs Streamed',
                value: '${data.totalTracksPlayed}',
                caption: 'Active listening plays',
              ),
            ),
          ],
        ),

        const SizedBox(height: 10),

        Row(
          children: [
            Expanded(
              child: _buildBentoCard(
                tokens: tokens,
                icon: Icons.group_outlined,
                iconColor: const Color(0xFFA855F7),
                title: 'Artists Discovered',
                value: '${data.uniqueArtistsCount}',
                caption: 'Catalog variety',
              ),
            ),
            const SizedBox(width: 10),
            Expanded(
              child: _buildBentoCard(
                tokens: tokens,
                icon: Icons.task_alt_rounded,
                iconColor: tokens.accent,
                title: 'Completion Rate',
                value: '$completionPct%',
                caption: 'Tracks heard fully',
              ),
            ),
          ],
        ),

        const SizedBox(height: 14),

        // Prime Listening Vibe
        Container(
          padding: const EdgeInsets.all(14),
          decoration: BoxDecoration(
            color: tokens.surfaceElevated,
            borderRadius: BorderRadius.circular(tokens.radiusCard),
          ),
          child: Row(
            children: [
              Icon(Icons.wb_twilight_rounded, color: tokens.accent, size: 20),
              const SizedBox(width: 10),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      'Peak Sonic Habit',
                      style: TextStyle(color: tokens.textSecondary, fontSize: 12),
                    ),
                    const SizedBox(height: 2),
                    Text(
                      data.primeListeningTime,
                      style: TextStyle(
                        color: tokens.textPrimary,
                        fontSize: 14,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),

        const SizedBox(height: 14),

        // Top Artist Spotlight
        if (data.detailedTopArtists.isNotEmpty) ...[
          Text(
            'Top Artist Spotlight',
            style: TextStyle(color: tokens.textPrimary, fontSize: 14, fontWeight: FontWeight.w700),
          ),
          const SizedBox(height: 8),
          _buildArtistHighlightCard(tokens, data.detailedTopArtists.first),
        ],
      ],
    );
  }

  Widget _buildBentoCard({
    required AppTokens tokens,
    required IconData icon,
    required Color iconColor,
    required String title,
    required String value,
    required String caption,
  }) {
    return Container(
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: tokens.surfaceElevated,
        borderRadius: BorderRadius.circular(tokens.radiusCard),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Icon(icon, color: iconColor, size: 16),
              const SizedBox(width: 6),
              Expanded(
                child: Text(
                  title,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(color: tokens.textSecondary, fontSize: 12),
                ),
              ),
            ],
          ),
          const SizedBox(height: 8),
          Text(
            value,
            style: TextStyle(
              color: tokens.textPrimary,
              fontSize: 20,
              fontWeight: FontWeight.w800,
              letterSpacing: -0.5,
            ),
          ),
          const SizedBox(height: 3),
          Text(
            caption,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: TextStyle(color: tokens.textMuted, fontSize: 12),
          ),
        ],
      ),
    );
  }

  Widget _buildArtistHighlightCard(AppTokens tokens, ArtistInsight artist) {
    final mins = (artist.totalTime.inSeconds / 60).toStringAsFixed(1);
    final share = (artist.sharePercentage * 100).toStringAsFixed(0);

    return Container(
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: tokens.surfaceElevated,
        borderRadius: BorderRadius.circular(tokens.radiusCard),
      ),
      child: Row(
        children: [
          Container(
            width: 44,
            height: 44,
            decoration: BoxDecoration(
              color: tokens.accent.withValues(alpha: 0.16),
              shape: BoxShape.circle,
            ),
            child: Center(
              child: Icon(Icons.person_rounded, color: tokens.accent, size: 24),
            ),
          ),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  artist.name,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(
                    color: tokens.textPrimary,
                    fontSize: 14,
                    fontWeight: FontWeight.w700,
                  ),
                ),
                const SizedBox(height: 3),
                Text(
                  '${artist.playCount} plays • $mins mins ($share% of your listening)',
                  style: TextStyle(color: tokens.textSecondary, fontSize: 12),
                ),
              ],
            ),
          ),
          Container(
            padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
            decoration: BoxDecoration(
              color: tokens.accent.withValues(alpha: 0.15),
              borderRadius: BorderRadius.circular(tokens.radiusPill),
            ),
            child: Text(
              '#1 ARTIST',
              style: TextStyle(
                color: tokens.accent,
                fontSize: 12,
                fontWeight: FontWeight.w800,
                letterSpacing: 0.5,
              ),
            ),
          ),
        ],
      ),
    );
  }

  // ==========================================
  // TAB 2: TOP SONGS
  // ==========================================
  Widget _buildTopSongsTab(BuildContext context, ListeningInsights data) {
    final tokens = context.tokens;

    if (data.detailedTopTracks.isEmpty) {
      return Center(
        child: Text(
          'No songs streamed in this timeframe yet.',
          style: TextStyle(color: tokens.textMuted, fontSize: 13),
        ),
      );
    }

    return ListView(
      padding: const EdgeInsets.fromLTRB(20, 8, 20, 24),
      children: [
        // Queue All Button
        Row(
          mainAxisAlignment: MainAxisAlignment.spaceBetween,
          children: [
            Text(
              'Your Most Played Tracks',
              style: TextStyle(color: tokens.textPrimary, fontSize: 14, fontWeight: FontWeight.w700),
            ),
            TextButton.icon(
              icon: Icon(Icons.playlist_play_rounded, size: 18, color: tokens.accent),
              label: Text(
                'Play Top Tracks',
                style: TextStyle(color: tokens.accent, fontSize: 12, fontWeight: FontWeight.w700),
              ),
              style: TextButton.styleFrom(
                padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
                backgroundColor: tokens.accent.withValues(alpha: 0.15),
                shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(tokens.radiusPill)),
              ),
              onPressed: () {
                final tracks = data.topTracks;
                if (tracks.isNotEmpty) {
                  ref.read(audioHandlerProvider).setQueue(tracks);
                  ScaffoldMessenger.of(context).showSnackBar(
                    SnackBar(
                      content: Text('Playing Top ${tracks.length} Wrapped tracks'),
                      backgroundColor: tokens.card,
                    ),
                  );
                }
              },
            ),
          ],
        ),

        const SizedBox(height: 10),

        for (int i = 0; i < data.detailedTopTracks.length; i++) ...[
          _buildTopTrackRow(context, tokens, i + 1, data.detailedTopTracks[i]),
          if (i < data.detailedTopTracks.length - 1)
            Divider(color: tokens.surfaceHighlight, height: 1),
        ],
      ],
    );
  }

  Widget _buildTopTrackRow(BuildContext context, AppTokens tokens, int rank, TrackInsight item) {
    final track = item.track;
    final mins = (item.totalTime.inSeconds / 60).toStringAsFixed(1);

    Color rankColor = tokens.textSecondary;
    if (rank == 1) rankColor = tokens.accent;
    if (rank == 2) rankColor = tokens.textPrimary;
    if (rank == 3) rankColor = tokens.textSecondary;

    return InkWell(
      borderRadius: BorderRadius.circular(tokens.radiusCard),
      onTap: () {
        ref.read(audioHandlerProvider).setQueue([track]);
      },
      child: Padding(
        padding: const EdgeInsets.symmetric(vertical: 8, horizontal: 4),
        child: Row(
          children: [
            // Rank Number
            SizedBox(
              width: 24,
              child: Text(
                '$rank',
                style: TextStyle(
                  color: rankColor,
                  fontSize: 14,
                  fontWeight: FontWeight.w800,
                ),
              ),
            ),
            const SizedBox(width: 8),

            // Artwork
            ClipRRect(
              borderRadius: BorderRadius.circular(tokens.radiusCard),
              child: Container(
                width: 40,
                height: 40,
                color: tokens.surfaceElevated,
                child: AppNetworkImage(
                  imageUrl: track.coverUrl,
                  width: 40,
                  height: 40,
                  fit: BoxFit.cover,
                  placeholderIcon: Icons.music_note,
                ),
              ),
            ),
            const SizedBox(width: 12),

            // Title & Artist
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    track.title,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(
                      color: tokens.textPrimary,
                      fontSize: 13,
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                  const SizedBox(height: 2),
                  Text(
                    track.artist,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(
                      color: tokens.textSecondary,
                      fontSize: 12,
                    ),
                  ),
                ],
              ),
            ),
            const SizedBox(width: 8),

            // Plays & Duration
            Column(
              crossAxisAlignment: CrossAxisAlignment.end,
              children: [
                Text(
                  '${item.playCount} plays',
                  style: TextStyle(
                    color: tokens.accent,
                    fontSize: 12,
                    fontWeight: FontWeight.w700,
                  ),
                ),
                const SizedBox(height: 2),
                Text(
                  '$mins mins',
                  style: TextStyle(
                    color: tokens.textSecondary,
                    fontSize: 12,
                  ),
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }

  // ==========================================
  // TAB 3: TOP ARTISTS
  // ==========================================
  Widget _buildTopArtistsTab(BuildContext context, ListeningInsights data) {
    final tokens = context.tokens;

    if (data.detailedTopArtists.isEmpty) {
      return Center(
        child: Text(
          'No artist data logged for this timeframe.',
          style: TextStyle(color: tokens.textMuted, fontSize: 13),
        ),
      );
    }

    return ListView(
      padding: const EdgeInsets.fromLTRB(20, 8, 20, 24),
      children: [
        for (int i = 0; i < data.detailedTopArtists.length; i++) ...[
          _buildArtistRow(context, tokens, i + 1, data.detailedTopArtists[i]),
          if (i < data.detailedTopArtists.length - 1)
            Divider(color: tokens.surfaceHighlight, height: 1),
        ],
      ],
    );
  }

  Widget _buildArtistRow(BuildContext context, AppTokens tokens, int rank, ArtistInsight artist) {
    final mins = (artist.totalTime.inSeconds / 60).toStringAsFixed(1);
    final sharePct = (artist.sharePercentage * 100).toStringAsFixed(0);

    Color rankColor = tokens.textSecondary;
    if (rank == 1) rankColor = tokens.accent;
    if (rank == 2) rankColor = tokens.textPrimary;
    if (rank == 3) rankColor = tokens.textSecondary;

    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 10, horizontal: 4),
      child: Column(
        children: [
          Row(
            children: [
              SizedBox(
                width: 24,
                child: Text(
                  '$rank',
                  style: TextStyle(
                    color: rankColor,
                    fontSize: 14,
                    fontWeight: FontWeight.w800,
                  ),
                ),
              ),
              const SizedBox(width: 8),
              Container(
                width: 38,
                height: 38,
                decoration: BoxDecoration(
                  color: tokens.accent.withValues(alpha: 0.14),
                  shape: BoxShape.circle,
                ),
                child: Center(
                  child: Text(
                    artist.name.isNotEmpty ? artist.name.substring(0, 1).toUpperCase() : '?',
                    style: TextStyle(
                      color: tokens.accent,
                      fontWeight: FontWeight.w800,
                      fontSize: 15,
                    ),
                  ),
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      artist.name,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: TextStyle(
                        color: tokens.textPrimary,
                        fontSize: 14,
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                    const SizedBox(height: 2),
                    Text(
                      '${artist.playCount} plays • $mins mins',
                      style: TextStyle(color: tokens.textSecondary, fontSize: 12),
                    ),
                  ],
                ),
              ),
              Text(
                '$sharePct%',
                style: TextStyle(
                  color: tokens.accent,
                  fontSize: 13,
                  fontWeight: FontWeight.w800,
                ),
              ),
            ],
          ),
          const SizedBox(height: 6),
          // Share percentage bar
          ClipRRect(
            borderRadius: BorderRadius.circular(tokens.radiusPill),
            child: LinearProgressIndicator(
              value: artist.sharePercentage.clamp(0.02, 1.0),
              backgroundColor: tokens.surfaceElevated,
              valueColor: AlwaysStoppedAnimation(tokens.accent),
              minHeight: 3.5,
            ),
          ),
        ],
      ),
    );
  }

  // ==========================================
  // TAB 4: LISTENING RHYTHM & 24H CLOCK
  // ==========================================
  Widget _buildRhythmTab(BuildContext context, ListeningInsights data) {
    final tokens = context.tokens;
    final maxBucket = data.hourlyDistribution.reduce((a, b) => a > b ? a : b);

    return ListView(
      padding: const EdgeInsets.fromLTRB(20, 8, 20, 24),
      children: [
        Text(
          '24-Hour Listening Activity',
          style: TextStyle(color: tokens.textPrimary, fontSize: 14, fontWeight: FontWeight.w700),
        ),
        const SizedBox(height: 4),
        Text(
          'Shows how your listening rhythm shifts across the day',
          style: TextStyle(color: tokens.textMuted, fontSize: 12),
        ),
        const SizedBox(height: 16),

        // Visual 24h Bar Chart
        Container(
          height: 130,
          padding: const EdgeInsets.all(12),
          decoration: BoxDecoration(
            color: tokens.surfaceElevated,
            borderRadius: BorderRadius.circular(tokens.radiusCard),
          ),
          child: Column(
            children: [
              Expanded(
                child: Row(
                  crossAxisAlignment: CrossAxisAlignment.end,
                  children: [
                    for (int h = 0; h < 24; h++) ...[
                      Expanded(
                        child: LayoutBuilder(
                          builder: (context, constraints) {
                            final val = data.hourlyDistribution[h];
                            final double heightFactor =
                                maxBucket > 0 ? (val / maxBucket).clamp(0.04, 1.0) : 0.04;
                            final bool isPeak = val == maxBucket && maxBucket > 0;

                            return Tooltip(
                              message: '$h:00 - $val plays',
                              child: Padding(
                                padding: const EdgeInsets.symmetric(horizontal: 1),
                                child: Container(
                                  height: constraints.maxHeight * heightFactor,
                                  decoration: BoxDecoration(
                                    color: isPeak
                                        ? tokens.accent
                                        : (val > 0
                                            ? tokens.accent.withValues(alpha: 0.4)
                                            : tokens.card),
                                    borderRadius: BorderRadius.circular(2),
                                  ),
                                ),
                              ),
                            );
                          },
                        ),
                      ),
                    ],
                  ],
                ),
              ),
              const SizedBox(height: 8),
              Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: [
                  Text('12 AM', style: TextStyle(color: tokens.textSecondary, fontSize: 12)),
                  Text('6 AM', style: TextStyle(color: tokens.textSecondary, fontSize: 12)),
                  Text('12 PM', style: TextStyle(color: tokens.textSecondary, fontSize: 12)),
                  Text('6 PM', style: TextStyle(color: tokens.textSecondary, fontSize: 12)),
                  Text('11 PM', style: TextStyle(color: tokens.textSecondary, fontSize: 12)),
                ],
              ),
            ],
          ),
        ),

        const SizedBox(height: 16),

        // Time quadrant breakdown
        Text(
          'Day Quadrant Distribution',
          style: TextStyle(color: tokens.textPrimary, fontSize: 14, fontWeight: FontWeight.w700),
        ),
        const SizedBox(height: 10),
        _buildQuadrantRow(tokens, 'Morning', '5 AM - 12 PM', _sumRange(data.hourlyDistribution, 5, 12), const Color(0xFFF59E0B)),
        const SizedBox(height: 8),
        _buildQuadrantRow(tokens, 'Afternoon', '12 PM - 5 PM', _sumRange(data.hourlyDistribution, 12, 17), const Color(0xFF38BDF8)),
        const SizedBox(height: 8),
        _buildQuadrantRow(tokens, 'Evening', '5 PM - 10 PM', _sumRange(data.hourlyDistribution, 17, 22), tokens.accent),
        const SizedBox(height: 8),
        _buildQuadrantRow(tokens, 'Night', '10 PM - 5 AM', _sumNight(data.hourlyDistribution), const Color(0xFFA855F7)),
      ],
    );
  }

  int _sumRange(List<int> list, int start, int end) {
    int sum = 0;
    for (int i = start; i < end && i < list.length; i++) {
      sum += list[i];
    }
    return sum;
  }

  int _sumNight(List<int> list) {
    int sum = 0;
    for (int i = 22; i < 24; i++) {
      sum += list[i];
    }
    for (int i = 0; i < 5; i++) {
      sum += list[i];
    }
    return sum;
  }

  Widget _buildQuadrantRow(AppTokens tokens, String name, String timeRange, int count, Color accentColor) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
      decoration: BoxDecoration(
        color: tokens.surfaceElevated,
        borderRadius: BorderRadius.circular(tokens.radiusCard),
      ),
      child: Row(
        children: [
          Container(
            width: 8,
            height: 8,
            decoration: BoxDecoration(color: accentColor, shape: BoxShape.circle),
          ),
          const SizedBox(width: 10),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  name,
                  style: TextStyle(color: tokens.textPrimary, fontSize: 13, fontWeight: FontWeight.w600),
                ),
                Text(timeRange, style: TextStyle(color: tokens.textSecondary, fontSize: 12)),
              ],
            ),
          ),
          Text(
            '$count plays',
            style: TextStyle(color: accentColor, fontSize: 12, fontWeight: FontWeight.w700),
          ),
        ],
      ),
    );
  }

  // ==========================================
  // TAB 5: SHAREABLE WRAPPED CARD
  // ==========================================
  Widget _buildShareCardTab(BuildContext context, ListeningInsights data) {
    final tokens = context.tokens;
    final hours = (data.totalListeningTime.inMinutes / 60).toStringAsFixed(1);
    final topArtist = data.detailedTopArtists.isNotEmpty ? data.detailedTopArtists.first.name : 'Unknown';
    final topSong = data.topTracks.isNotEmpty ? data.topTracks.first.title : 'None';

    return ListView(
      padding: const EdgeInsets.fromLTRB(20, 8, 20, 24),
      children: [
        // The Wrapped Poster Card
        Center(
          child: Container(
            width: 390,
            decoration: BoxDecoration(
              borderRadius: BorderRadius.circular(28),
              border: Border.all(
                color: tokens.accent.withValues(alpha: 0.34),
                width: 1.2,
              ),
              gradient: LinearGradient(
                begin: Alignment.topLeft,
                end: Alignment.bottomRight,
                colors: [
                  Color.alphaBlend(
                    tokens.accent.withValues(alpha: 0.24),
                    const Color(0xFF141418),
                  ),
                  const Color(0xFF0E0E12),
                  Color.alphaBlend(
                    const Color(0xFF7C3AED).withValues(alpha: 0.14),
                    const Color(0xFF0A0A0D),
                  ),
                ],
              ),
              boxShadow: [
                BoxShadow(
                  color: tokens.accent.withValues(alpha: 0.14),
                  blurRadius: 32,
                  spreadRadius: -4,
                  offset: const Offset(0, 10),
                ),
                const BoxShadow(
                  color: Color(0x80000000),
                  blurRadius: 28,
                  offset: Offset(0, 12),
                ),
              ],
            ),
            padding: const EdgeInsets.all(24),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                // Softify Wrapped branding header
                Row(
                  mainAxisAlignment: MainAxisAlignment.spaceBetween,
                  children: [
                    Row(
                      children: [
                        Container(
                          padding: const EdgeInsets.all(7),
                          decoration: BoxDecoration(
                            color: tokens.accent.withValues(alpha: 0.22),
                            shape: BoxShape.circle,
                            border: Border.all(
                              color: tokens.accent.withValues(alpha: 0.45),
                              width: 0.8,
                            ),
                          ),
                          child: Icon(Icons.graphic_eq_rounded, color: tokens.accent, size: 16),
                        ),
                        const SizedBox(width: 9),
                        Text(
                          'SOFTIFY WRAPPED',
                          style: TextStyle(
                            fontFamily: AppTheme.fontDisplay,
                            color: tokens.textPrimary,
                            fontWeight: FontWeight.w900,
                            letterSpacing: 1.4,
                            fontSize: 13,
                          ),
                        ),
                      ],
                    ),
                    Container(
                      padding: const EdgeInsets.symmetric(horizontal: 11, vertical: 5),
                      decoration: BoxDecoration(
                        color: Colors.white.withValues(alpha: 0.08),
                        borderRadius: BorderRadius.circular(tokens.radiusPill),
                        border: Border.all(color: Colors.white.withValues(alpha: 0.14)),
                      ),
                      child: Text(
                        data.timeframe.label.toUpperCase(),
                        style: TextStyle(
                          color: tokens.accent,
                          fontWeight: FontWeight.w800,
                          fontSize: 10.5,
                          letterSpacing: 0.6,
                        ),
                      ),
                    ),
                  ],
                ),

                const SizedBox(height: 22),

                // Archetype Badge
                Container(
                  padding: const EdgeInsets.all(14),
                  decoration: BoxDecoration(
                    color: Colors.white.withValues(alpha: 0.05),
                    borderRadius: BorderRadius.circular(20),
                    border: Border.all(color: Colors.white.withValues(alpha: 0.08)),
                  ),
                  child: Row(
                    children: [
                      Container(
                        width: 48,
                        height: 48,
                        alignment: Alignment.center,
                        decoration: BoxDecoration(
                          color: tokens.accent.withValues(alpha: 0.14),
                          borderRadius: BorderRadius.circular(14),
                        ),
                        child: Text(data.archetype.emoji, style: const TextStyle(fontSize: 26)),
                      ),
                      const SizedBox(width: 12),
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              'MY LISTENING PERSONA',
                              style: TextStyle(
                                color: tokens.accent,
                                fontWeight: FontWeight.w800,
                                fontSize: 10.5,
                                letterSpacing: 1.0,
                              ),
                            ),
                            const SizedBox(height: 3),
                            Text(
                              data.archetype.title,
                              style: AppTheme.editorial(
                                fontSize: 23,
                                color: tokens.textPrimary,
                                fontWeight: FontWeight.w600,
                              ),
                            ),
                          ],
                        ),
                      ),
                    ],
                  ),
                ),

                const SizedBox(height: 16),

                // Hero Stats Row
                Row(
                  children: [
                    Expanded(
                      child: Container(
                        padding: const EdgeInsets.all(14),
                        decoration: BoxDecoration(
                          color: Colors.white.withValues(alpha: 0.04),
                          borderRadius: BorderRadius.circular(18),
                          border: Border.all(color: Colors.white.withValues(alpha: 0.07)),
                        ),
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              'HOURS',
                              style: TextStyle(
                                color: tokens.textSecondary,
                                fontSize: 10.5,
                                fontWeight: FontWeight.w800,
                                letterSpacing: 0.9,
                              ),
                            ),
                            const SizedBox(height: 4),
                            Text(
                              hours,
                              style: AppTheme.tabularTimestamp(
                                fontSize: 26,
                                color: tokens.accent,
                                fontWeight: FontWeight.w900,
                              ),
                            ),
                          ],
                        ),
                      ),
                    ),
                    const SizedBox(width: 10),
                    Expanded(
                      child: Container(
                        padding: const EdgeInsets.all(14),
                        decoration: BoxDecoration(
                          color: Colors.white.withValues(alpha: 0.04),
                          borderRadius: BorderRadius.circular(18),
                          border: Border.all(color: Colors.white.withValues(alpha: 0.07)),
                        ),
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              'TRACKS PLAYED',
                              style: TextStyle(
                                color: tokens.textSecondary,
                                fontSize: 10.5,
                                fontWeight: FontWeight.w800,
                                letterSpacing: 0.9,
                              ),
                            ),
                            const SizedBox(height: 4),
                            Text(
                              '${data.totalTracksPlayed}',
                              style: AppTheme.tabularTimestamp(
                                fontSize: 26,
                                color: tokens.textPrimary,
                                fontWeight: FontWeight.w900,
                              ),
                            ),
                          ],
                        ),
                      ),
                    ),
                  ],
                ),

                const SizedBox(height: 12),

                // Top Artist & Song mini cards
                Container(
                  padding: const EdgeInsets.all(14),
                  decoration: BoxDecoration(
                    color: Colors.white.withValues(alpha: 0.04),
                    borderRadius: BorderRadius.circular(18),
                    border: Border.all(color: Colors.white.withValues(alpha: 0.07)),
                  ),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Row(
                        children: [
                          Icon(Icons.person_rounded, size: 14, color: tokens.accent),
                          const SizedBox(width: 6),
                          Text(
                            'TOP ARTIST',
                            style: TextStyle(
                              color: tokens.textSecondary,
                              fontSize: 10.5,
                              fontWeight: FontWeight.w800,
                              letterSpacing: 0.9,
                            ),
                          ),
                        ],
                      ),
                      const SizedBox(height: 3),
                      Text(
                        topArtist,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: TextStyle(
                          color: tokens.accent,
                          fontSize: 15.5,
                          fontWeight: FontWeight.w800,
                        ),
                      ),
                      Padding(
                        padding: const EdgeInsets.symmetric(vertical: 10),
                        child: Divider(color: Colors.white.withValues(alpha: 0.08), height: 1),
                      ),
                      Row(
                        children: [
                          Icon(Icons.music_note_rounded, size: 14, color: tokens.textSecondary),
                          const SizedBox(width: 6),
                          Text(
                            'TOP SONG',
                            style: TextStyle(
                              color: tokens.textSecondary,
                              fontSize: 10.5,
                              fontWeight: FontWeight.w800,
                              letterSpacing: 0.9,
                            ),
                          ),
                        ],
                      ),
                      const SizedBox(height: 3),
                      Text(
                        topSong,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: TextStyle(
                          color: tokens.textPrimary,
                          fontSize: 15,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                    ],
                  ),
                ),

                const SizedBox(height: 18),

                // Footer
                Row(
                  mainAxisAlignment: MainAxisAlignment.spaceBetween,
                  children: [
                    Text(
                      '100% On-Device & Private',
                      style: TextStyle(color: tokens.textSecondary, fontSize: 11.5),
                    ),
                    Text(
                      '#SoftifyWrapped',
                      style: TextStyle(
                        color: tokens.accent,
                        fontSize: 12,
                        fontWeight: FontWeight.w800,
                      ),
                    ),
                  ],
                ),
              ],
            ),
          ),
        ),

        const SizedBox(height: 20),

        // Copy Button
        Center(
          child: ElevatedButton.icon(
            icon: const Icon(Icons.copy_rounded, size: 16),
            label: const Text('Copy Wrapped Story to Clipboard'),
            style: ElevatedButton.styleFrom(
              backgroundColor: tokens.accent,
              foregroundColor: Colors.black,
              elevation: 0,
              padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 12),
              shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(tokens.radiusPill)),
              textStyle: const TextStyle(fontWeight: FontWeight.w700, fontSize: 13),
            ),
            onPressed: () {
              final shareText = '''
🎧 My Softify Wrapped (${data.timeframe.label})
⏱️ Total Listened: $hours hours (${data.totalListeningTime.inMinutes} mins)
🎵 Songs Streamed: ${data.totalTracksPlayed}
👥 Artists Discovered: ${data.uniqueArtistsCount}
🌟 Persona: ${data.archetype.title} ${data.archetype.emoji}
🎤 Top Artist: $topArtist
🎶 Top Track: $topSong
#SoftifyWrapped #PrivateMusic
'''.trim();

              Clipboard.setData(ClipboardData(text: shareText));
              ScaffoldMessenger.of(context).showSnackBar(
                SnackBar(
                  content: const Text('Copied Softify Wrapped story to clipboard! 📋'),
                  backgroundColor: tokens.card,
                ),
              );
            },
          ),
        ),
      ],
    );
  }
}
