import 'dart:async';
import 'dart:convert';
import 'dart:math' as math;
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/native/softify_rust_core.dart';
import '../../data/database/app_database.dart';
import '../../data/player/rust_audio_player.dart';
import '../../data/resolvers/monochrome_stream_resolver.dart';
import '../../services/autoeq_service.dart';
import '../../services/deepmix_model_service.dart';
import '../providers/equalizer_providers.dart';
import '../providers/player_providers.dart';
import '../providers/settings_providers.dart';
import '../providers/spatial_fx_provider.dart';

enum _LabPage { hub, equalizer, fx, transition, audiopass }

enum _EqTab { graph, bands, autoeq }

/// OLED Bento Audio Lab inspired by the reference UI recording:
/// Pure black (#000000) canvas, #141416 rounded cards, #1D1D20 inner wells,
/// crisp white active pills/toggles, interactive spline EQ curve, 3D room cube,
/// Reverb presets, 8D orbital audio, Dolby Atmos, Mono, Speed, and Automix.
class AudioLabScreen extends ConsumerStatefulWidget {
  const AudioLabScreen({super.key});

  @override
  ConsumerState<AudioLabScreen> createState() => _AudioLabScreenState();
}

class _AudioLabScreenState extends ConsumerState<AudioLabScreen> {
  static const _bg = Color(0xFF000000);
  static const _card = Color(0xFF141416);
  static const _well = Color(0xFF1D1D20);
  static const _border = Color(0x14FFFFFF);
  static const _muted = Color(0xFF8E8E93);

  _LabPage _page = _LabPage.hub;
  _EqTab _eqTab = _EqTab.graph;
  String _reverbPreset = 'Room';
  int _selectedBand = 0;
  double _playbackSpeed = 1.0;
  bool _preservePitch = true;
  double _pitchSemitones = 0.0;
  int _tempoMatch = 2; // 0 Off, 1 Gentle, 2 Full
  bool _alwaysMix = true;
  bool _gaplessAlbums = true;
  bool _gaplessNoCrossfade = false;
  int _transitionStyle = 2; // 0 Auto, 1 Manual, 2 CrossMix
  bool _enableFade = false;
  double _fadeLengthSec = 2.0;
  bool _loudnessOn = false;
  bool _normalizationOn = false;
  int _replayGainMode = 0; // 0 Track, 1 Album
  double _preampDb = 0.0;
  bool _autoPreamp = false;
  bool _crossfeedEnabled = false;
  int _crossfeedPreset = 1; // 0 Light, 1 Natural, 2 Strong
  bool _exponentialVolume = false;
  String _autoEqQuery = '';
  Timer? _autoEqDebounce;
  List<AutoEqEntry> _autoEqResults = const [];
  bool _autoEqLoading = false;
  bool _autoEqRemoteTried = false;
  String? _autoEqApplyingPath;
  final TextEditingController _monochromeUrlCtrl = TextEditingController();
  final Map<String, MonochromeServerStatus> _serverStatuses = {};
  DeepMixModelState _deepMixState = DeepMixModelState.notDownloaded;
  double _deepMixProgress = 0.0;
  String _deepMixLabel = '';
  bool _deepMixChecked = false;

  Future<void> _checkDeepMixModels() async {
    if (_deepMixChecked) return;
    _deepMixChecked = true;
    final ready = await DeepMixModelService.instance.isReady();
    if (!mounted) return;
    setState(() {
      _deepMixState = ready ? DeepMixModelState.ready : DeepMixModelState.notDownloaded;
    });
  }

  Future<void> _downloadDeepMixModels() async {
    if (_deepMixState == DeepMixModelState.downloading) return;
    setState(() {
      _deepMixState = DeepMixModelState.downloading;
      _deepMixProgress = 0.0;
      _deepMixLabel = 'Starting download…';
    });
    final ok = await DeepMixModelService.instance.downloadAll(
      onProgress: (progress, label) {
        if (!mounted) return;
        setState(() {
          _deepMixProgress = progress;
          _deepMixLabel = label;
        });
      },
    );
    if (!mounted) return;
    setState(() {
      _deepMixState = ok ? DeepMixModelState.ready : DeepMixModelState.error;
      _deepMixLabel = ok ? '3 MIT ONNX models ready' : 'Download failed — retry';
    });
  }

  @override
  void dispose() {
    _autoEqDebounce?.cancel();
    _monochromeUrlCtrl.dispose();
    super.dispose();
  }

  void _syncLabDsp() {
    final cfPct = switch (_crossfeedPreset) { 0 => 20, 2 => 50, _ => 35 };
    RustSoftifyAudioPlayer.activeInstance?.setLabConfig(
      bitPerfect: _bitPerfect,
      preampDb: _preampDb,
      loudnessContour: _loudnessOn,
      loudnessNorm: _normalizationOn,
      crossfeedEnabled: _crossfeedEnabled,
      crossfeedPct: cfPct,
      pitchSemitones: _pitchSemitones,
    );
  }

  Future<void> _saveMonochromeServers(List<String> urls) async {
    MonochromeStreamResolver.setServers(urls);
    try {
      final db = ref.read(databaseProvider);
      await db.into(db.settings).insertOnConflictUpdate(
            SettingRow(key: 'monochrome_servers', value: jsonEncode(MonochromeStreamResolver.servers)),
          );
    } catch (_) {}
    if (mounted) setState(() {});
  }

  Future<void> _addMonochromeServer() async {
    final raw = _monochromeUrlCtrl.text.trim().replaceAll(RegExp(r'/+$'), '');
    if (!raw.startsWith('http://') && !raw.startsWith('https://')) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Enter a full https:// or http:// server URL')),
      );
      return;
    }
    final next = [...MonochromeStreamResolver.servers];
    if (!next.contains(raw)) next.add(raw);
    _monochromeUrlCtrl.clear();
    await _saveMonochromeServers(next);
    _probeMonochromeServer(raw);
  }

  Future<void> _probeMonochromeServer(String url) async {
    if (!mounted) return;
    setState(() => _serverStatuses[url] = MonochromeServerStatus.checking);
    final status = await MonochromeStreamResolver.probeServer(url);
    if (!mounted) return;
    setState(() => _serverStatuses[url] = status);
  }

  Future<void> _runAutoEqSearch(String query) async {
    if (!mounted) return;
    setState(() {
      _autoEqLoading = true;
      _autoEqRemoteTried = true;
    });
    try {
      final results = await AutoEqService.instance.search(query, limit: 35);
      if (!mounted || query != _autoEqQuery) return;
      setState(() {
        _autoEqResults = results;
        _autoEqLoading = false;
      });
    } catch (_) {
      if (!mounted) return;
      setState(() => _autoEqLoading = false);
    }
  }
  double _nodeQ = 1.41;
  int _nodeType = 1; // 0 Low shelf, 1 Peak, 2 High shelf
  bool _dacAutoUse = false;
  bool _hiRes32Bit = false;
  bool _bitPerfect = false;

  static const _nodeColors = <Color>[
    Color(0xFFF472B6),
    Color(0xFFFB923C),
    Color(0xFFFACC15),
    Color(0xFF4ADE80),
    Color(0xFF2DD4BF),
    Color(0xFF38BDF8),
    Color(0xFF818CF8),
    Color(0xFFC084FC),
    Color(0xFFE879F9),
    Color(0xFFFB7185),
  ];

  static const _freqLabels = <String>[
    '31', '62', '125', '250', '500', '1k', '2k', '4k', '8k', '16k',
  ];

  static const _reverbPresets = <String, double>{
    'Room': 0.30,
    'Studio': 0.22,
    'Bathroom': 0.42,
    'Plate': 0.36,
    'Hall': 0.56,
    'Dreamy': 0.72,
  };

  @override
  Widget build(BuildContext context) {
    return SliderTheme(
      data: _sleekSliderTheme(context),
      child: Scaffold(
        backgroundColor: _bg,
        body: SafeArea(
          child: AnimatedSwitcher(
            duration: const Duration(milliseconds: 220),
            switchInCurve: Curves.easeOutCubic,
            switchOutCurve: Curves.easeInCubic,
            child: switch (_page) {
              _LabPage.hub => _buildHub(context),
              _LabPage.equalizer => _buildEqualizer(context),
              _LabPage.fx => _buildFx(context),
              _LabPage.transition => _buildTransition(context),
              _LabPage.audiopass => _buildAudioPass(context),
            },
          ),
        ),
      ),
    );
  }

  Widget _circleBack(VoidCallback onTap) {
    return InkWell(
      onTap: onTap,
      borderRadius: BorderRadius.circular(20),
      child: Container(
        width: 38,
        height: 38,
        decoration: BoxDecoration(
          color: _well,
          shape: BoxShape.circle,
          border: Border.all(color: _border),
        ),
        child: const Icon(Icons.chevron_left_rounded, color: Colors.white, size: 22),
      ),
    );
  }

  Widget _whiteToggle(bool value, ValueChanged<bool> onChanged) {
    // Matches the exact Mochy pill toggle: muted slate track + crisp white thumb when ON
    return GestureDetector(
      onTap: () => onChanged(!value),
      behavior: HitTestBehavior.opaque,
      child: AnimatedContainer(
        duration: const Duration(milliseconds: 180),
        curve: Curves.easeOutCubic,
        width: 48,
        height: 28,
        padding: const EdgeInsets.all(3),
        decoration: BoxDecoration(
          borderRadius: BorderRadius.circular(14),
          color: value ? const Color(0xFF4F5158) : const Color(0xFF232327),
          border: Border.all(
            color: value ? const Color(0x33FFFFFF) : const Color(0x18FFFFFF),
            width: 0.8,
          ),
        ),
        child: AnimatedAlign(
          duration: const Duration(milliseconds: 180),
          curve: Curves.easeOutCubic,
          alignment: value ? Alignment.centerRight : Alignment.centerLeft,
          child: Container(
            width: 22,
            height: 22,
            decoration: BoxDecoration(
              shape: BoxShape.circle,
              color: value ? Colors.white : const Color(0xFF7A7C84),
              boxShadow: value
                  ? const [BoxShadow(color: Color(0x40000000), blurRadius: 4, offset: Offset(0, 1))]
                  : null,
            ),
          ),
        ),
      ),
    );
  }

  SliderThemeData _sleekSliderTheme(BuildContext context, {Color active = Colors.white}) {
    return SliderTheme.of(context).copyWith(
      trackHeight: 4.5,
      activeTrackColor: active,
      inactiveTrackColor: const Color(0xFF323237),
      thumbColor: active,
      overlayColor: active.withValues(alpha: 0.14),
      thumbShape: const RoundSliderThumbShape(enabledThumbRadius: 5.5),
      overlayShape: const RoundSliderOverlayShape(overlayRadius: 10),
      trackShape: const RoundedRectSliderTrackShape(),
      padding: const EdgeInsets.symmetric(vertical: 6),
    );
  }

  // ==================== HUB (Settings Bento Style) ====================
  Widget _buildHub(BuildContext context) {
    final eq = ref.watch(equalizerProvider);
    final fx = ref.watch(spatialFxProvider);
    final crossfade = ref.watch(crossfadeDurationProvider);
    final activeFxCount = [
      fx.reverbEnabled,
      fx.eightDEnabled,
      fx.dolbyAtmosEnabled,
      fx.spatial3dEnabled,
      fx.monoEnabled,
    ].where((b) => b).length;

    return ListView(
      key: const ValueKey('hub'),
      padding: const EdgeInsets.fromLTRB(16, 12, 16, 32),
      children: [
        Row(
          children: [
            _circleBack(() => Navigator.of(context).maybePop()),
            const SizedBox(width: 12),
            const Text(
              'Audio Lab',
              style: TextStyle(
                color: Colors.white,
                fontSize: 22,
                fontWeight: FontWeight.w800,
                letterSpacing: -0.4,
              ),
            ),
          ],
        ),
        const SizedBox(height: 22),
        const Text(
          'Audio Stuff',
          style: TextStyle(color: _muted, fontSize: 13.5, fontWeight: FontWeight.w600),
        ),
        const SizedBox(height: 10),
        Row(
          children: [
            Expanded(
              child: _bentoCard(
                icon: Icons.equalizer_rounded,
                title: 'Equalizer',
                subtitle: eq.enabled ? 'On · ${eq.currentPreset}' : 'Off',
                accentColor: const Color(0xFF5D8E4A),
                onTap: () => setState(() => _page = _LabPage.equalizer),
                decor: _BarsDecor(),
              ),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: _bentoCard(
                icon: Icons.play_arrow_rounded,
                title: 'Audio FX',
                subtitle: activeFxCount > 0 ? '$activeFxCount active' : '3D · 8D · Reverb',
                accentColor: const Color(0xFF5E548E),
                onTap: () => setState(() => _page = _LabPage.fx),
                decor: _TriangleDecor(),
              ),
            ),
          ],
        ),
        const SizedBox(height: 12),
        _wideBentoCard(
          icon: Icons.graphic_eq_rounded,
          title: 'Transition & Automix',
          subtitle: crossfade > 0 ? 'CROSSMIX · ${crossfade}s overlap' : 'Gapless playback',
          onTap: () => setState(() => _page = _LabPage.transition),
          decor: _WaveformDecor(),
        ),
        const SizedBox(height: 12),
        _wideBentoCard(
          icon: Icons.usb_rounded,
          title: 'Audio Pass',
          subtitle: 'DAC & Signal Path · NOT CONNECTED',
          onTap: () => setState(() => _page = _LabPage.audiopass),
          decor: _SignalDecor(),
        ),
        const SizedBox(height: 20),
        // Quick status summary card
        Container(
          padding: const EdgeInsets.all(16),
          decoration: BoxDecoration(
            color: _card,
            borderRadius: BorderRadius.circular(24),
            border: Border.all(color: _border),
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const Text(
                'Active Signal Chain',
                style: TextStyle(color: Colors.white, fontSize: 14, fontWeight: FontWeight.w700),
              ),
              const SizedBox(height: 6),
              Text(
                'EQ → Dolby Atmos → 3D Spatial → Reverb → 8D Orbital → Mono → Peak Limiter',
                style: TextStyle(color: Colors.white.withValues(alpha: 0.55), fontSize: 12, height: 1.4),
              ),
            ],
          ),
        ),
      ],
    );
  }

  Widget _bentoCard({
    required IconData icon,
    required String title,
    required String subtitle,
    required Color accentColor,
    required VoidCallback onTap,
    required CustomPainter decor,
  }) {
    return GestureDetector(
      onTap: onTap,
      child: Container(
        height: 126,
        clipBehavior: Clip.antiAlias,
        decoration: BoxDecoration(
          color: _card,
          borderRadius: BorderRadius.circular(24),
          border: Border.all(color: _border),
        ),
        child: Stack(
          children: [
            Positioned.fill(child: CustomPaint(painter: decor)),
            Padding(
              padding: const EdgeInsets.all(16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                mainAxisAlignment: MainAxisAlignment.end,
                children: [
                  Icon(icon, color: Colors.white, size: 22),
                  const SizedBox(height: 8),
                  Text(
                    title,
                    style: const TextStyle(color: Colors.white, fontSize: 16, fontWeight: FontWeight.w700),
                  ),
                  Text(
                    subtitle,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(color: _muted, fontSize: 11.5),
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _wideBentoCard({
    required IconData icon,
    required String title,
    required String subtitle,
    required VoidCallback onTap,
    required CustomPainter decor,
  }) {
    return GestureDetector(
      onTap: onTap,
      child: Container(
        height: 110,
        clipBehavior: Clip.antiAlias,
        decoration: BoxDecoration(
          color: _card,
          borderRadius: BorderRadius.circular(24),
          border: Border.all(color: _border),
        ),
        child: Stack(
          children: [
            Positioned.fill(child: CustomPaint(painter: decor)),
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 18, vertical: 16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  Icon(icon, color: Colors.white, size: 22),
                  const SizedBox(height: 8),
                  Text(
                    title,
                    style: const TextStyle(color: Colors.white, fontSize: 16, fontWeight: FontWeight.w700),
                  ),
                  Text(
                    subtitle,
                    style: const TextStyle(color: _muted, fontSize: 12),
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }

  // ==================== EQUALIZER ====================
  Widget _buildEqualizer(BuildContext context) {
    final eq = ref.watch(equalizerProvider);
    final eqNotifier = ref.read(equalizerProvider.notifier);

    return ListView(
      key: const ValueKey('equalizer'),
      padding: const EdgeInsets.fromLTRB(16, 12, 16, 32),
      children: [
        Row(
          children: [
            _circleBack(() => setState(() => _page = _LabPage.hub)),
            const SizedBox(width: 12),
            const Text(
              'Equalizer',
              style: TextStyle(color: Colors.white, fontSize: 20, fontWeight: FontWeight.w800),
            ),
          ],
        ),
        const SizedBox(height: 16),
        // Toggle card
        Container(
          padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
          decoration: BoxDecoration(
            color: _card,
            borderRadius: BorderRadius.circular(22),
            border: Border.all(color: _border),
          ),
          child: Row(
            children: [
              Container(
                width: 12,
                height: 12,
                decoration: BoxDecoration(
                  shape: BoxShape.circle,
                  color: eq.enabled ? Colors.white : _muted,
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    const Text(
                      'Equalizer',
                      style: TextStyle(color: Colors.white, fontWeight: FontWeight.w700, fontSize: 15),
                    ),
                    Text(
                      eq.enabled ? 'On · ${eq.currentPreset}' : 'Bypassed',
                      style: const TextStyle(color: _muted, fontSize: 12),
                    ),
                  ],
                ),
              ),
              _whiteToggle(eq.enabled, eqNotifier.setEnabled),
            ],
          ),
        ),
        const SizedBox(height: 14),
        // Segmented control: Graph | Bands | AutoEQ
        Container(
          padding: const EdgeInsets.all(4),
          decoration: BoxDecoration(
            color: _card,
            borderRadius: BorderRadius.circular(28),
            border: Border.all(color: _border),
          ),
          child: Row(
            children: [
              _segTab('Graph', _eqTab == _EqTab.graph, () => setState(() => _eqTab = _EqTab.graph)),
              _segTab('Bands', _eqTab == _EqTab.bands, () => setState(() => _eqTab = _EqTab.bands)),
              _segTab('AutoEQ', _eqTab == _EqTab.autoeq, () {
                setState(() => _eqTab = _EqTab.autoeq);
                if (!_autoEqRemoteTried && !_autoEqLoading) {
                  _runAutoEqSearch(_autoEqQuery);
                }
              }),
            ],
          ),
        ),
        const SizedBox(height: 18),
        Row(
          children: [
            const Text(
              'PRESETS',
              style: TextStyle(color: _muted, fontSize: 11.5, fontWeight: FontWeight.w700, letterSpacing: 1.1),
            ),
            const Spacer(),
            TextButton.icon(
              onPressed: eqNotifier.resetToFlat,
              icon: const Icon(Icons.refresh_rounded, color: Colors.white, size: 16),
              label: const Text('Reset', style: TextStyle(color: Colors.white, fontSize: 12.5)),
            ),
          ],
        ),
        SizedBox(
          height: 36,
          child: ListView.separated(
            scrollDirection: Axis.horizontal,
            itemCount: EqualizerPreset.defaultPresets.length,
            separatorBuilder: (_, __) => const SizedBox(width: 8),
            itemBuilder: (_, i) {
              final p = EqualizerPreset.defaultPresets[i];
              final active = eq.currentPreset == p.name;
              return GestureDetector(
                onTap: () => eqNotifier.selectPreset(p.name),
                child: AnimatedContainer(
                  duration: const Duration(milliseconds: 160),
                  padding: const EdgeInsets.symmetric(horizontal: 16),
                  alignment: Alignment.center,
                  decoration: BoxDecoration(
                    color: active ? Colors.white : _card,
                    borderRadius: BorderRadius.circular(18),
                    border: Border.all(color: active ? Colors.white : _border),
                  ),
                  child: Text(
                    p.name,
                    style: TextStyle(
                      color: active ? Colors.black : Colors.white,
                      fontWeight: FontWeight.w700,
                      fontSize: 12.5,
                    ),
                  ),
                ),
              );
            },
          ),
        ),
        const SizedBox(height: 18),
        if (_eqTab == _EqTab.graph) ...[
          _buildGraphEditor(eq, eqNotifier),
          const SizedBox(height: 14),
          _buildSelectedNodeCard(eq, eqNotifier),
          const SizedBox(height: 14),
          _buildPreampCard(),
        ],
        if (_eqTab == _EqTab.bands) _buildBandsEditor(eq, eqNotifier),
        if (_eqTab == _EqTab.autoeq) _buildAutoEqList(eqNotifier),
      ],
    );
  }

  Widget _segTab(String label, bool active, VoidCallback onTap) {
    return Expanded(
      child: GestureDetector(
        onTap: onTap,
        child: AnimatedContainer(
          duration: const Duration(milliseconds: 180),
          padding: const EdgeInsets.symmetric(vertical: 9),
          alignment: Alignment.center,
          decoration: BoxDecoration(
            color: active ? Colors.white : Colors.transparent,
            borderRadius: BorderRadius.circular(24),
          ),
          child: Text(
            label,
            style: TextStyle(
              color: active ? Colors.black : Colors.white,
              fontWeight: FontWeight.w700,
              fontSize: 13.5,
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildGraphEditor(EqualizerState eq, EqualizerNotifier eqNotifier) {
    final selGain = eq.bandGains.length > _selectedBand ? eq.bandGains[_selectedBand] : 0.0;
    final selColor = _nodeColors[_selectedBand % _nodeColors.length];
    return Container(
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: _card,
        borderRadius: BorderRadius.circular(24),
        border: Border.all(color: _border),
      ),
      child: Column(
        children: [
          Row(
            children: [
              const Text(
                'FREQUENCY RESPONSE',
                style: TextStyle(color: _muted, fontSize: 11, fontWeight: FontWeight.w700, letterSpacing: 1.0),
              ),
              const Spacer(),
              Text(
                '${_freqLabels[_selectedBand]}Hz ${selGain >= 0 ? '+' : ''}${selGain.toStringAsFixed(1)} dB',
                style: TextStyle(color: selColor, fontSize: 12.5, fontWeight: FontWeight.w700),
              ),
            ],
          ),
          const SizedBox(height: 12),
          LayoutBuilder(
            builder: (ctx, c) {
              final w = c.maxWidth;
              const h = 210.0;
              return GestureDetector(
                onPanUpdate: (details) {
                  final idx = ((details.localPosition.dx / w) * 10).floor().clamp(0, 9);
                  final db = (12.0 - (details.localPosition.dy / h) * 24.0).clamp(-12.0, 12.0);
                  setState(() => _selectedBand = idx);
                  eqNotifier.setBandGain(idx, db);
                },
                onTapDown: (details) {
                  final idx = ((details.localPosition.dx / w) * 10).floor().clamp(0, 9);
                  final db = (12.0 - (details.localPosition.dy / h) * 24.0).clamp(-12.0, 12.0);
                  setState(() => _selectedBand = idx);
                  eqNotifier.setBandGain(idx, db);
                },
                child: SizedBox(
                  width: w,
                  height: h,
                  child: CustomPaint(
                    painter: _EqCurvePainter(
                      gains: eq.bandGains,
                      selectedIndex: _selectedBand,
                      colors: _nodeColors,
                    ),
                  ),
                ),
              );
            },
          ),
        ],
      ),
    );
  }

  Widget _buildSelectedNodeCard(EqualizerState eq, EqualizerNotifier eqNotifier) {
    final g = _selectedBand < eq.bandGains.length ? eq.bandGains[_selectedBand] : 0.0;
    return Container(
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: _card,
        borderRadius: BorderRadius.circular(24),
        border: Border.all(color: _border),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            '${_freqLabels[_selectedBand]}Hz node',
            style: const TextStyle(color: Colors.white, fontSize: 15, fontWeight: FontWeight.w700),
          ),
          Text(
            '${_nodeType == 0 ? 'low shelf' : _nodeType == 1 ? 'peak' : 'high shelf'} · Q ${_nodeQ.toStringAsFixed(1)} · ${g >= 0 ? '+' : ''}${g.toStringAsFixed(1)} dB',
            style: const TextStyle(color: _muted, fontSize: 11.5),
          ),
          const SizedBox(height: 12),
          Container(
            padding: const EdgeInsets.all(4),
            decoration: BoxDecoration(color: _well, borderRadius: BorderRadius.circular(22)),
            child: Row(
              children: [
                _segTab('Low shelf', _nodeType == 0, () => setState(() => _nodeType = 0)),
                _segTab('Peak', _nodeType == 1, () => setState(() => _nodeType = 1)),
                _segTab('High shelf', _nodeType == 2, () => setState(() => _nodeType = 2)),
              ],
            ),
          ),
          const SizedBox(height: 10),
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              const Text('GAIN', style: TextStyle(color: _muted, fontSize: 11, fontWeight: FontWeight.w700)),
              Text('${g >= 0 ? '+' : ''}${g.toStringAsFixed(1)} dB', style: const TextStyle(color: Colors.white, fontSize: 12)),
            ],
          ),
          Slider(
            value: g.clamp(-12.0, 12.0),
            min: -12,
            max: 12,
            activeColor: _nodeColors[_selectedBand % _nodeColors.length],
            inactiveColor: Colors.white12,
            onChanged: (v) => eqNotifier.setBandGain(_selectedBand, v),
          ),
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              const Text('Q FACTOR', style: TextStyle(color: _muted, fontSize: 11, fontWeight: FontWeight.w700)),
              Text(_nodeQ.toStringAsFixed(2), style: const TextStyle(color: Colors.white, fontSize: 12)),
            ],
          ),
          Slider(
            value: _nodeQ,
            min: 0.4,
            max: 6.0,
            activeColor: Colors.white,
            inactiveColor: Colors.white12,
            onChanged: (v) => setState(() => _nodeQ = v),
          ),
        ],
      ),
    );
  }

  Widget _buildPreampCard() {
    return Container(
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: _card,
        borderRadius: BorderRadius.circular(24),
        border: Border.all(color: _border),
      ),
      child: Column(
        children: [
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              const Text('Preamp', style: TextStyle(color: Colors.white, fontWeight: FontWeight.w700, fontSize: 14.5)),
              Text('${_preampDb >= 0 ? '+' : ''}${_preampDb.toStringAsFixed(1)} dB', style: const TextStyle(color: _muted, fontSize: 12.5)),
            ],
          ),
          Slider(
            value: _preampDb,
            min: -12,
            max: 12,
            activeColor: Colors.white,
            inactiveColor: Colors.white12,
            onChanged: (v) {
              setState(() => _preampDb = v);
              _syncLabDsp();
            },
          ),
          Row(
            children: [
              const Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text('Auto preamp', style: TextStyle(color: Colors.white, fontWeight: FontWeight.w600, fontSize: 14)),
                    Text('Limiter catches any peaks automatically', style: TextStyle(color: _muted, fontSize: 11.5)),
                  ],
                ),
              ),
              _whiteToggle(_autoPreamp, (v) {
                setState(() {
                  _autoPreamp = v;
                  if (v) _preampDb = 0.0;
                });
                _syncLabDsp();
              }),
            ],
          ),
        ],
      ),
    );
  }

  Widget _buildBandsEditor(EqualizerState eq, EqualizerNotifier eqNotifier) {
    return Container(
      padding: const EdgeInsets.fromLTRB(10, 18, 10, 14),
      decoration: BoxDecoration(
        color: _card,
        borderRadius: BorderRadius.circular(24),
        border: Border.all(color: _border),
      ),
      child: SizedBox(
        height: 260,
        child: Row(
          children: List.generate(10, (i) {
            final gain = (i < eq.bandGains.length ? eq.bandGains[i] : 0.0).clamp(-12.0, 12.0);
            return Expanded(
              child: Column(
                children: [
                  Text(
                    '${gain >= 0 ? '+' : ''}${gain.toStringAsFixed(0)}',
                    style: TextStyle(color: _nodeColors[i], fontSize: 10.5, fontWeight: FontWeight.w700),
                  ),
                  Expanded(
                    child: RotatedBox(
                      quarterTurns: 3,
                      child: SliderTheme(
                        data: SliderTheme.of(context).copyWith(
                          trackHeight: 4,
                          thumbShape: const RoundSliderThumbShape(enabledThumbRadius: 7),
                          overlayShape: const RoundSliderOverlayShape(overlayRadius: 12),
                        ),
                        child: Slider(
                          value: gain,
                          min: -12,
                          max: 12,
                          activeColor: _nodeColors[i],
                          inactiveColor: Colors.white12,
                          onChanged: (v) => eqNotifier.setBandGain(i, v),
                        ),
                      ),
                    ),
                  ),
                  Text(
                    _freqLabels[i],
                    style: const TextStyle(color: _muted, fontSize: 10.5, fontWeight: FontWeight.w600),
                  ),
                ],
              ),
            );
          }),
        ),
      ),
    );
  }

  Widget _buildAutoEqList(EqualizerNotifier eqNotifier) {
    final profiles = <(String, String, List<double>)>[
      ('Sennheiser HD 600', 'oratory1990 · Harman Over-Ear', [5.0, 4.0, 1.5, 0, -1, 0, 0.5, -1.5, 1.0, 0.5]),
      ('Sony WH-1000XM5', 'oratory1990 · Harman Over-Ear', [-2.5, -3.5, -3.5, -2, 1, 2, 2.5, 1.5, 0.5, 1.0]),
      ('AirPods Pro 2', 'crinacle · 711', [1.5, 1.0, -1.0, -1, 0, 0.5, 1.5, 1.5, 0, 0.5]),
      ('Audio-Technica ATH-M50x', 'oratory1990 · Harman Over-Ear', [1.0, -1.5, -2.5, -1, 1.5, 1.0, 0.5, -1.5, -1.5, 0]),
      ('1Custom SA02', 'crinacle · 711', [2.0, 1.5, 0.0, -0.5, 0.5, 1.0, 0.5, -1.0, -0.5, 0.5]),
      ('1MORE Aero (ANC On)', 'HypetheSonics · GRAS RA0045', [-1.5, -2.0, -1.0, 0.5, 1.0, 1.5, 1.0, 0.0, -1.0, 0.5]),
    ].where((p) => _autoEqQuery.isEmpty || p.$1.toLowerCase().contains(_autoEqQuery.toLowerCase())).toList();
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        const Text(
          'HEADPHONE CORRECTION',
          style: TextStyle(color: _muted, fontSize: 11, fontWeight: FontWeight.w700, letterSpacing: 1.1),
        ),
        const SizedBox(height: 10),
        TextField(
          onChanged: (v) {
            setState(() => _autoEqQuery = v);
            _autoEqDebounce?.cancel();
            _autoEqDebounce = Timer(
              const Duration(milliseconds: 240),
              () => _runAutoEqSearch(v),
            );
          },
          style: const TextStyle(color: Colors.white, fontSize: 13.5),
          decoration: InputDecoration(
            hintText: 'Search 5,000+ models (e.g. HD 600, Rockerz)',
            hintStyle: const TextStyle(color: _muted),
            prefixIcon: const Icon(Icons.search_rounded, color: _muted, size: 19),
            filled: true,
            fillColor: _card,
            contentPadding: const EdgeInsets.symmetric(vertical: 10),
            border: OutlineInputBorder(
              borderRadius: BorderRadius.circular(20),
              borderSide: const BorderSide(color: _border),
            ),
            enabledBorder: OutlineInputBorder(
              borderRadius: BorderRadius.circular(20),
              borderSide: const BorderSide(color: _border),
            ),
          ),
        ),
        const SizedBox(height: 12),
        if (_autoEqLoading)
          const Padding(
            padding: EdgeInsets.only(bottom: 10),
            child: LinearProgressIndicator(
              minHeight: 2,
              backgroundColor: Colors.white12,
              valueColor: AlwaysStoppedAnimation<Color>(Colors.white70),
            ),
          ),
        if (_autoEqResults.isNotEmpty)
          for (final entry in _autoEqResults)
            Container(
              margin: const EdgeInsets.only(bottom: 10),
              decoration: BoxDecoration(
                color: _card,
                borderRadius: BorderRadius.circular(20),
                border: Border.all(color: _border),
              ),
              child: ListTile(
                title: Text(entry.name, style: const TextStyle(color: Colors.white, fontWeight: FontWeight.w700)),
                subtitle: Text('${entry.source} · AutoEq DB', style: const TextStyle(color: _muted, fontSize: 12)),
                trailing: _autoEqApplyingPath == entry.path
                    ? const SizedBox(
                        width: 18,
                        height: 18,
                        child: CircularProgressIndicator(strokeWidth: 2, color: Colors.white70),
                      )
                    : const Icon(Icons.download_done_rounded, color: Colors.white54),
                onTap: () async {
                  setState(() => _autoEqApplyingPath = entry.path);
                  final gains = await AutoEqService.instance.fetch10BandCurve(entry);
                  if (!mounted) return;
                  setState(() => _autoEqApplyingPath = null);
                  if (gains == null) {
                    ScaffoldMessenger.of(context).showSnackBar(
                      SnackBar(content: Text('Could not fetch AutoEQ curve for ${entry.name}')),
                    );
                    return;
                  }
                  for (int i = 0; i < 10 && i < gains.length; i++) {
                    eqNotifier.setBandGain(i, gains[i]);
                  }
                  ScaffoldMessenger.of(context).showSnackBar(
                    SnackBar(content: Text('Applied AutoEQ: ${entry.name}')),
                  );
                },
              ),
            )
        else
          for (final p in profiles)
            Container(
              margin: const EdgeInsets.only(bottom: 10),
              decoration: BoxDecoration(
                color: _card,
                borderRadius: BorderRadius.circular(20),
                border: Border.all(color: _border),
              ),
              child: ListTile(
                title: Text(p.$1, style: const TextStyle(color: Colors.white, fontWeight: FontWeight.w700)),
                subtitle: Text(p.$2, style: const TextStyle(color: _muted, fontSize: 12)),
                trailing: const Icon(Icons.check_circle_outline_rounded, color: Colors.white54),
                onTap: () {
                  for (int i = 0; i < 10; i++) {
                    eqNotifier.setBandGain(i, p.$3[i]);
                  }
                  ScaffoldMessenger.of(context).showSnackBar(
                    SnackBar(content: Text('Applied AutoEQ: ${p.$1}')),
                  );
                },
              ),
            ),
      ],
    );
  }

  // ==================== AUDIO FX (3D Sims, Reverb, 8D, Atmos, Mono, Speed) ====================
  Widget _buildFx(BuildContext context) {
    final fx = ref.watch(spatialFxProvider);
    final fxNotifier = ref.read(spatialFxProvider.notifier);

    return ListView(
      key: const ValueKey('fx'),
      padding: const EdgeInsets.fromLTRB(16, 12, 16, 32),
      children: [
        Row(
          children: [
            _circleBack(() => setState(() => _page = _LabPage.hub)),
            const Spacer(),
            const Text('Audio FX', style: TextStyle(color: _muted, fontSize: 13, fontWeight: FontWeight.w600)),
          ],
        ),
        const SizedBox(height: 8),
        const Text(
          'Audio',
          style: TextStyle(color: Color(0xFF8E8E93), fontSize: 28, fontWeight: FontWeight.w700, height: 1.0),
        ),
        const Text(
          'FX',
          style: TextStyle(color: Colors.white, fontSize: 52, fontWeight: FontWeight.w900, height: 0.95),
        ),
        const SizedBox(height: 16),

        // 1. 3D Sims Card with Wireframe Room Illustration
        Container(
          padding: const EdgeInsets.all(14),
          decoration: BoxDecoration(
            color: _card,
            borderRadius: BorderRadius.circular(24),
            border: Border.all(color: _border),
          ),
          child: Column(
            children: [
              Container(
                height: 130,
                width: double.infinity,
                decoration: BoxDecoration(
                  color: const Color(0xFF0A0A0C),
                  borderRadius: BorderRadius.circular(18),
                ),
                child: CustomPaint(painter: _CubeRoomPainter(active: fx.spatial3dEnabled)),
              ),
              const SizedBox(height: 10),
              Row(
                children: [
                  const Text('3D Sims', style: TextStyle(color: Colors.white, fontSize: 16, fontWeight: FontWeight.w700)),
                  const Spacer(),
                  _whiteToggle(fx.spatial3dEnabled, (v) => fxNotifier.update(fx.copyWith(spatial3dEnabled: v))),
                ],
              ),
              if (fx.spatial3dEnabled)
                Slider(
                  value: fx.spatial3dWidth,
                  min: 0.1,
                  max: 1.0,
                  activeColor: Colors.white,
                  inactiveColor: Colors.white12,
                  onChanged: (v) => fxNotifier.update(fx.copyWith(spatial3dWidth: v)),
                ),
            ],
          ),
        ),
        const SizedBox(height: 14),

        // 2. Reverb Card with Presets & Mix Slider
        Container(
          padding: const EdgeInsets.all(16),
          decoration: BoxDecoration(
            color: _card,
            borderRadius: BorderRadius.circular(24),
            border: Border.all(color: _border),
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  const Text('Reverb', style: TextStyle(color: Colors.white, fontSize: 16, fontWeight: FontWeight.w700)),
                  const Spacer(),
                  _whiteToggle(fx.reverbEnabled, (v) => fxNotifier.update(fx.copyWith(reverbEnabled: v))),
                ],
              ),
              const SizedBox(height: 10),
              SizedBox(
                height: 34,
                child: ListView.separated(
                  scrollDirection: Axis.horizontal,
                  itemCount: _reverbPresets.length,
                  separatorBuilder: (_, __) => const SizedBox(width: 8),
                  itemBuilder: (_, i) {
                    final entry = _reverbPresets.entries.elementAt(i);
                    final active = _reverbPreset == entry.key;
                    return GestureDetector(
                      onTap: () {
                        setState(() => _reverbPreset = entry.key);
                        fxNotifier.update(fx.copyWith(reverbEnabled: true, reverbMix: entry.value));
                      },
                      child: Container(
                        padding: const EdgeInsets.symmetric(horizontal: 14),
                        alignment: Alignment.center,
                        decoration: BoxDecoration(
                          color: active ? Colors.white : _well,
                          borderRadius: BorderRadius.circular(18),
                        ),
                        child: Text(
                          entry.key,
                          style: TextStyle(
                            color: active ? Colors.black : Colors.white,
                            fontWeight: FontWeight.w700,
                            fontSize: 12.5,
                          ),
                        ),
                      ),
                    );
                  },
                ),
              ),
              const SizedBox(height: 14),
              Container(
                padding: const EdgeInsets.all(14),
                decoration: BoxDecoration(color: _well, borderRadius: BorderRadius.circular(18)),
                child: Column(
                  children: [
                    Row(
                      mainAxisAlignment: MainAxisAlignment.spaceBetween,
                      children: [
                        const Text('Mix', style: TextStyle(color: Colors.white, fontWeight: FontWeight.w600)),
                        Text('${(fx.reverbMix * 100).round()}%', style: const TextStyle(color: Colors.white70)),
                      ],
                    ),
                    Slider(
                      value: fx.reverbMix,
                      min: 0.05,
                      max: 0.85,
                      activeColor: Colors.white,
                      inactiveColor: Colors.white12,
                      onChanged: (v) => fxNotifier.update(fx.copyWith(reverbMix: v)),
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),
        const SizedBox(height: 14),

        // 3. 8D Spatial Radar + Dolby Atmos + Crossfeed + Mono
        Container(
          padding: const EdgeInsets.all(16),
          decoration: BoxDecoration(
            color: _card,
            borderRadius: BorderRadius.circular(24),
            border: Border.all(color: _border),
          ),
          child: Column(
            children: [
              Row(
                children: [
                  const Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text('8D Audio', style: TextStyle(color: Colors.white, fontSize: 15.5, fontWeight: FontWeight.w700)),
                        Text('Rotating spatial sound that moves around you', style: TextStyle(color: _muted, fontSize: 11.5)),
                      ],
                    ),
                  ),
                  _whiteToggle(fx.eightDEnabled, (v) => fxNotifier.update(fx.copyWith(eightDEnabled: v))),
                ],
              ),
              const SizedBox(height: 12),
              _EightDRadar(enabled: fx.eightDEnabled, speedHz: fx.eightDSpeedHz),
              const SizedBox(height: 10),
              Row(
                children: [
                  _speedChip('Chill', 0.10, fx.eightDSpeedHz, (hz) => fxNotifier.update(fx.copyWith(eightDEnabled: true, eightDSpeedHz: hz))),
                  const SizedBox(width: 8),
                  _speedChip('Balanced', 0.18, fx.eightDSpeedHz, (hz) => fxNotifier.update(fx.copyWith(eightDEnabled: true, eightDSpeedHz: hz))),
                  const SizedBox(width: 8),
                  _speedChip('Extreme', 0.30, fx.eightDSpeedHz, (hz) => fxNotifier.update(fx.copyWith(eightDEnabled: true, eightDSpeedHz: hz))),
                ],
              ),
              if (fx.eightDEnabled) ...[
                const SizedBox(height: 8),
                Row(
                  mainAxisAlignment: MainAxisAlignment.spaceBetween,
                  children: [
                    const Text('Rotation speed', style: TextStyle(color: _muted, fontSize: 11.5)),
                    Text('${fx.eightDSpeedHz.toStringAsFixed(2)} Hz', style: const TextStyle(color: Colors.white, fontSize: 11.5)),
                  ],
                ),
                Slider(
                  value: fx.eightDSpeedHz,
                  min: 0.08,
                  max: 0.50,
                  activeColor: Colors.white,
                  inactiveColor: Colors.white12,
                  onChanged: (v) => fxNotifier.update(fx.copyWith(eightDSpeedHz: v)),
                ),
              ],
              const Divider(color: Color(0x14FFFFFF), height: 22),
              Row(
                children: [
                  const Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text('Dolby Atmos Surround', style: TextStyle(color: Colors.white, fontSize: 15, fontWeight: FontWeight.w700)),
                        Text('Deep bass warmth & crisp airy stage', style: TextStyle(color: _muted, fontSize: 11.5)),
                      ],
                    ),
                  ),
                  _whiteToggle(fx.dolbyAtmosEnabled, (v) => fxNotifier.update(fx.copyWith(dolbyAtmosEnabled: v))),
                ],
              ),
              const Divider(color: Color(0x14FFFFFF), height: 22),
              Row(
                children: [
                  const Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text('Crossfeed', style: TextStyle(color: Colors.white, fontSize: 15, fontWeight: FontWeight.w700)),
                        Text('Natural headphone head-shadow blending', style: TextStyle(color: _muted, fontSize: 11.5)),
                      ],
                    ),
                  ),
                  _whiteToggle(_crossfeedEnabled, (v) {
                    setState(() => _crossfeedEnabled = v);
                    _syncLabDsp();
                  }),
                ],
              ),
              if (_crossfeedEnabled) ...[
                const SizedBox(height: 8),
                Container(
                  padding: const EdgeInsets.all(4),
                  decoration: BoxDecoration(color: _well, borderRadius: BorderRadius.circular(22)),
                  child: Row(
                    children: [
                      _segTab('Light', _crossfeedPreset == 0, () {
                        setState(() => _crossfeedPreset = 0);
                        _syncLabDsp();
                      }),
                      _segTab('Natural', _crossfeedPreset == 1, () {
                        setState(() => _crossfeedPreset = 1);
                        _syncLabDsp();
                      }),
                      _segTab('Strong', _crossfeedPreset == 2, () {
                        setState(() => _crossfeedPreset = 2);
                        _syncLabDsp();
                      }),
                    ],
                  ),
                ),
              ],
              const Divider(color: Color(0x14FFFFFF), height: 22),
              Row(
                children: [
                  const Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text('Mono Audio', style: TextStyle(color: Colors.white, fontSize: 15, fontWeight: FontWeight.w700)),
                        Text('Combine left & right into one balanced channel', style: TextStyle(color: _muted, fontSize: 11.5)),
                      ],
                    ),
                  ),
                  _whiteToggle(fx.monoEnabled, (v) => fxNotifier.update(fx.copyWith(monoEnabled: v))),
                ],
              ),
            ],
          ),
        ),
        const SizedBox(height: 14),

        // 3b. Loudness / Normalization / ReplayGain Card
        Container(
          padding: const EdgeInsets.all(16),
          decoration: BoxDecoration(
            color: _card,
            borderRadius: BorderRadius.circular(24),
            border: Border.all(color: _border),
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  const Text('Loudness', style: TextStyle(color: Colors.white, fontWeight: FontWeight.w600, fontSize: 15)),
                  const Spacer(),
                  _whiteToggle(_loudnessOn, (v) {
                    setState(() => _loudnessOn = v);
                    _syncLabDsp();
                  }),
                ],
              ),
              Row(
                children: [
                  const Text('Audio normalization', style: TextStyle(color: Colors.white, fontWeight: FontWeight.w600, fontSize: 15)),
                  const Spacer(),
                  _whiteToggle(_normalizationOn, (v) {
                    setState(() => _normalizationOn = v);
                    _syncLabDsp();
                  }),
                ],
              ),
              const SizedBox(height: 8),
              const Text('REPLAYGAIN', style: TextStyle(color: _muted, fontSize: 11, fontWeight: FontWeight.w700, letterSpacing: 1.1)),
              const SizedBox(height: 8),
              Container(
                padding: const EdgeInsets.all(4),
                decoration: BoxDecoration(color: _well, borderRadius: BorderRadius.circular(22)),
                child: Row(
                  children: [
                    _segTab('Track', _replayGainMode == 0, () => setState(() => _replayGainMode = 0)),
                    _segTab('Album', _replayGainMode == 1, () => setState(() => _replayGainMode = 1)),
                  ],
                ),
              ),
            ],
          ),
        ),
        const SizedBox(height: 14),

        // 4. Playback Speed Card
        Container(
          padding: const EdgeInsets.all(16),
          decoration: BoxDecoration(
            color: _card,
            borderRadius: BorderRadius.circular(24),
            border: Border.all(color: _border),
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  const Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text('Playback speed', style: TextStyle(color: Colors.white, fontSize: 15.5, fontWeight: FontWeight.w700)),
                        Text('Pitch stays where it is', style: TextStyle(color: _muted, fontSize: 11.5)),
                      ],
                    ),
                  ),
                  Text('${_playbackSpeed.toStringAsFixed(2)}×', style: const TextStyle(color: Colors.white, fontWeight: FontWeight.w800)),
                ],
              ),
              const SizedBox(height: 12),
              Row(
                children: [
                  _speedPill('Normal', 1.0),
                  const SizedBox(width: 6),
                  _speedPill('Slowed', 0.85),
                  const SizedBox(width: 6),
                  _speedPill('Slowed+Rev', 0.82, withReverb: true),
                  const SizedBox(width: 6),
                  _speedPill('Nightcore', 1.25),
                ],
              ),
              const SizedBox(height: 8),
              Row(
                children: [
                  const Text('Exponential volume', style: TextStyle(color: Colors.white, fontWeight: FontWeight.w600)),
                  const Spacer(),
                  _whiteToggle(_exponentialVolume, (v) => setState(() => _exponentialVolume = v)),
                ],
              ),
              const SizedBox(height: 12),
              Slider(
                value: _playbackSpeed,
                min: 0.5,
                max: 1.5,
                activeColor: Colors.white,
                inactiveColor: Colors.white12,
                onChanged: (v) => setState(() => _playbackSpeed = v),
              ),
              Row(
                children: [
                  const Text('Preserve pitch', style: TextStyle(color: Colors.white, fontWeight: FontWeight.w600)),
                  const Spacer(),
                  _whiteToggle(_preservePitch, (v) => setState(() => _preservePitch = v)),
                ],
              ),
              Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: [
                  const Text('Pitch', style: TextStyle(color: Colors.white, fontWeight: FontWeight.w600)),
                  Text('${_pitchSemitones.round()} semitones', style: const TextStyle(color: _muted, fontSize: 12)),
                ],
              ),
              Slider(
                value: _pitchSemitones,
                min: -6,
                max: 6,
                divisions: 12,
                activeColor: Colors.white,
                inactiveColor: Colors.white12,
                onChanged: (v) {
                  setState(() => _pitchSemitones = v);
                  _syncLabDsp();
                },
              ),
            ],
          ),
        ),
        const SizedBox(height: 12),
        const CrossfadeSettingsCard(),
      ],
    );
  }

  Widget _speedPill(String label, double speed, {bool withReverb = false}) {
    final active = (_playbackSpeed - speed).abs() < 0.02;
    return Expanded(
      child: GestureDetector(
        onTap: () {
          setState(() => _playbackSpeed = speed);
          if (withReverb) {
            final fx = ref.read(spatialFxProvider);
            ref.read(spatialFxProvider.notifier).update(fx.copyWith(reverbEnabled: true, reverbMix: 0.55));
          }
        },
        child: Container(
          padding: const EdgeInsets.symmetric(vertical: 8),
          alignment: Alignment.center,
          decoration: BoxDecoration(
            color: active ? Colors.white : _well,
            borderRadius: BorderRadius.circular(18),
          ),
          child: Text(
            label,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: TextStyle(
              color: active ? Colors.black : Colors.white,
              fontWeight: FontWeight.w700,
              fontSize: 11.5,
            ),
          ),
        ),
      ),
    );
  }

  // ==================== TRANSITION / AUTOMIX ====================
  Widget _buildTransition(BuildContext context) {
    final crossfade = ref.watch(crossfadeDurationProvider);
    final lengthIdx = crossfade <= 3 ? 0 : (crossfade <= 7 ? 1 : 2);
    final isGaplessActive = crossfade == 0 || _gaplessNoCrossfade;
    final effectiveStyle = isGaplessActive ? -1 : _transitionStyle;

    return ListView(
      key: const ValueKey('transition'),
      padding: const EdgeInsets.fromLTRB(16, 12, 16, 32),
      children: [
        Row(
          children: [
            _circleBack(() => setState(() => _page = _LabPage.hub)),
            const SizedBox(width: 12),
            const Text('Transition', style: TextStyle(color: Colors.white, fontSize: 20, fontWeight: FontWeight.w800)),
          ],
        ),
        const SizedBox(height: 18),
        // Transition mode selector cards
        Container(
          padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 10),
          decoration: BoxDecoration(
            color: _card,
            borderRadius: BorderRadius.circular(22),
            border: Border.all(color: _border),
          ),
          child: Row(
            children: [
              const Expanded(
                child: Text('Gapless playback without crossfade', style: TextStyle(color: Colors.white, fontWeight: FontWeight.w600, fontSize: 13.5)),
              ),
              _whiteToggle(isGaplessActive, (v) {
                setState(() => _gaplessNoCrossfade = v);
                if (v) {
                  ref.read(crossfadeDurationProvider.notifier).setDuration(0);
                  RustSoftifyAudioPlayer.activeInstance
                      ?.setMixConfig(gapless: true, crossfadeMs: 0);
                  SoftifyRustCore.instance
                      .setMixConfig(gapless: true, crossfadeMs: 0);
                } else {
                  final sec = ref.read(crossfadeDurationProvider);
                  final targetSec = sec > 0 ? sec : 6;
                  ref.read(crossfadeDurationProvider.notifier).setDuration(targetSec);
                  RustSoftifyAudioPlayer.activeInstance
                      ?.setMixConfig(gapless: false, crossfadeMs: targetSec * 1000);
                  SoftifyRustCore.instance
                      .setMixConfig(gapless: false, crossfadeMs: targetSec * 1000);
                }
              }),
            ],
          ),
        ),
        const SizedBox(height: 12),
        Row(
          children: [
            _segTab('Auto', effectiveStyle == 0, () {
              setState(() {
                _transitionStyle = 0;
                _gaplessNoCrossfade = false;
              });
              final sec = ref.read(crossfadeDurationProvider);
              final targetSec = sec > 0 ? sec : 5;
              ref.read(crossfadeDurationProvider.notifier).setDuration(targetSec);
              RustSoftifyAudioPlayer.activeInstance
                  ?.setMixConfig(gapless: false, crossfadeMs: targetSec * 1000);
              SoftifyRustCore.instance
                  .setMixConfig(gapless: false, crossfadeMs: targetSec * 1000);
            }),
            _segTab('Manual', effectiveStyle == 1, () {
              setState(() {
                _transitionStyle = 1;
                _gaplessNoCrossfade = false;
              });
              final sec = ref.read(crossfadeDurationProvider);
              final targetSec = sec > 0 ? sec : 4;
              ref.read(crossfadeDurationProvider.notifier).setDuration(targetSec);
              RustSoftifyAudioPlayer.activeInstance
                  ?.setMixConfig(gapless: false, crossfadeMs: targetSec * 1000);
              SoftifyRustCore.instance
                  .setMixConfig(gapless: false, crossfadeMs: targetSec * 1000);
            }),
            _segTab('CrossMix', effectiveStyle == 2, () {
              setState(() {
                _transitionStyle = 2;
                _gaplessNoCrossfade = false;
              });
              final sec = ref.read(crossfadeDurationProvider);
              final targetSec = sec > 0 ? sec : 6;
              ref.read(crossfadeDurationProvider.notifier).setDuration(targetSec);
              RustSoftifyAudioPlayer.activeInstance
                  ?.setMixConfig(gapless: false, crossfadeMs: targetSec * 1000);
              SoftifyRustCore.instance
                  .setMixConfig(gapless: false, crossfadeMs: targetSec * 1000);
            }),
          ],
        ),
        const SizedBox(height: 12),
        Container(
          padding: const EdgeInsets.all(16),
          decoration: BoxDecoration(
            color: _card,
            borderRadius: BorderRadius.circular(24),
            border: Border.all(color: _border),
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const Text('Length', style: TextStyle(color: Colors.white, fontSize: 15.5, fontWeight: FontWeight.w700)),
              const SizedBox(height: 4),
              const Text(
                'How long the two songs play together. Long blends overlap smoothly without cutting vocals.',
                style: TextStyle(color: _muted, fontSize: 12, height: 1.35),
              ),
              const SizedBox(height: 12),
              Container(
                padding: const EdgeInsets.all(4),
                decoration: BoxDecoration(color: _well, borderRadius: BorderRadius.circular(24)),
                child: Row(
                  children: [
                    _segTab('Short', lengthIdx == 0, () {
                      setState(() => _gaplessNoCrossfade = false);
                      ref.read(crossfadeDurationProvider.notifier).setDuration(3);
                      RustSoftifyAudioPlayer.activeInstance?.setMixConfig(gapless: false, crossfadeMs: 3000);
                      SoftifyRustCore.instance.setMixConfig(gapless: false, crossfadeMs: 3000);
                    }),
                    _segTab('Medium', lengthIdx == 1, () {
                      setState(() => _gaplessNoCrossfade = false);
                      ref.read(crossfadeDurationProvider.notifier).setDuration(6);
                      RustSoftifyAudioPlayer.activeInstance?.setMixConfig(gapless: false, crossfadeMs: 6000);
                      SoftifyRustCore.instance.setMixConfig(gapless: false, crossfadeMs: 6000);
                    }),
                    _segTab('Long', lengthIdx == 2, () {
                      setState(() => _gaplessNoCrossfade = false);
                      ref.read(crossfadeDurationProvider.notifier).setDuration(10);
                      RustSoftifyAudioPlayer.activeInstance?.setMixConfig(gapless: false, crossfadeMs: 10000);
                      SoftifyRustCore.instance.setMixConfig(gapless: false, crossfadeMs: 10000);
                    }),
                  ],
                ),
              ),
              const SizedBox(height: 18),
              const Text('Tempo match', style: TextStyle(color: Colors.white, fontSize: 15.5, fontWeight: FontWeight.w700)),
              const SizedBox(height: 10),
              Container(
                padding: const EdgeInsets.all(4),
                decoration: BoxDecoration(color: _well, borderRadius: BorderRadius.circular(24)),
                child: Row(
                  children: [
                    _segTab('Off', _tempoMatch == 0, () => setState(() => _tempoMatch = 0)),
                    _segTab('Gentle', _tempoMatch == 1, () => setState(() => _tempoMatch = 1)),
                    _segTab('Full', _tempoMatch == 2, () => setState(() => _tempoMatch = 2)),
                  ],
                ),
              ),
              const SizedBox(height: 16),
              Row(
                children: [
                  const Text('Always mix', style: TextStyle(color: Colors.white, fontWeight: FontWeight.w600, fontSize: 15)),
                  const Spacer(),
                  _whiteToggle(_alwaysMix, (v) => setState(() => _alwaysMix = v)),
                ],
              ),
            ],
          ),
        ),
        const SizedBox(height: 12),
        Container(
          padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 10),
          decoration: BoxDecoration(
            color: _card,
            borderRadius: BorderRadius.circular(22),
            border: Border.all(color: _border),
          ),
          child: Row(
            children: [
              const Text('Keep gapless albums intact', style: TextStyle(color: Colors.white, fontWeight: FontWeight.w600, fontSize: 14.5)),
              const Spacer(),
              _whiteToggle(_gaplessAlbums, (v) => setState(() => _gaplessAlbums = v)),
            ],
          ),
        ),
        const SizedBox(height: 12),
        Container(
          padding: const EdgeInsets.all(16),
          decoration: BoxDecoration(
            color: _card,
            borderRadius: BorderRadius.circular(22),
            border: Border.all(color: _border),
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  const Expanded(
                    child: Text('Pause, play & skip fade', style: TextStyle(color: Colors.white, fontWeight: FontWeight.w600, fontSize: 14.5)),
                  ),
                  _whiteToggle(_enableFade, (v) => setState(() => _enableFade = v)),
                ],
              ),
              if (_enableFade) ...[
                Row(
                  mainAxisAlignment: MainAxisAlignment.spaceBetween,
                  children: [
                    const Text('Fade length', style: TextStyle(color: _muted, fontSize: 12)),
                    Text('${_fadeLengthSec.toStringAsFixed(1)}s', style: const TextStyle(color: Colors.white, fontSize: 12)),
                  ],
                ),
                Slider(
                  value: _fadeLengthSec,
                  min: 0.5,
                  max: 10.0,
                  activeColor: Colors.white,
                  inactiveColor: Colors.white12,
                  onChanged: (v) => setState(() => _fadeLengthSec = v),
                ),
              ],
            ],
          ),
        ),
        const SizedBox(height: 12),
        Builder(builder: (_) {
          if (!_deepMixChecked) {
            Future.microtask(_checkDeepMixModels);
          }
          final ready = _deepMixState == DeepMixModelState.ready;
          final downloading = _deepMixState == DeepMixModelState.downloading;
          return Container(
            padding: const EdgeInsets.all(16),
            decoration: BoxDecoration(
              color: _card,
              borderRadius: BorderRadius.circular(22),
              border: Border.all(color: _border),
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Row(
                  children: [
                    const Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            'Deep Mix Models (On-Demand)',
                            style: TextStyle(color: Colors.white, fontWeight: FontWeight.w700, fontSize: 14.5),
                          ),
                          SizedBox(height: 2),
                          Text(
                            'Beat This! + Open-Unmix INT8 ONNX · 12.4 MB (MIT)',
                            style: TextStyle(color: _muted, fontSize: 11.5),
                          ),
                        ],
                      ),
                    ),
                    if (ready)
                      TextButton(
                        onPressed: () async {
                          await DeepMixModelService.instance.clearModels();
                          if (!mounted) return;
                          setState(() {
                            _deepMixState = DeepMixModelState.notDownloaded;
                            _deepMixProgress = 0.0;
                            _deepMixLabel = '';
                          });
                        },
                        child: const Text('Remove', style: TextStyle(color: Color(0xFFFB7185), fontWeight: FontWeight.w700)),
                      )
                    else
                      ElevatedButton(
                        onPressed: downloading ? null : _downloadDeepMixModels,
                        style: ElevatedButton.styleFrom(
                          backgroundColor: Colors.white,
                          foregroundColor: Colors.black,
                          shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(18)),
                          padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 8),
                        ),
                        child: Text(
                          downloading ? '${(_deepMixProgress * 100).round()}%' : 'Download',
                          style: const TextStyle(fontWeight: FontWeight.w800, fontSize: 12.5),
                        ),
                      ),
                  ],
                ),
                if (downloading) ...[
                  const SizedBox(height: 10),
                  LinearProgressIndicator(
                    value: _deepMixProgress,
                    minHeight: 3,
                    backgroundColor: Colors.white12,
                    valueColor: const AlwaysStoppedAnimation<Color>(Colors.white),
                  ),
                ],
                const SizedBox(height: 8),
                Text(
                  ready
                      ? 'Cached locally (beats_front, beats_main, voice). Active Rust real-time beat/vocal tracker remains enabled.'
                      : (_deepMixLabel.isNotEmpty
                          ? _deepMixLabel
                          : 'Zero APK bloat: downloads optional MIT models from realidkroo/mochy-deepmix only when requested.'),
                  style: TextStyle(
                    color: ready ? const Color(0xFF4ADE80) : _muted,
                    fontSize: 11.5,
                    height: 1.35,
                  ),
                ),
              ],
            ),
          );
        }),
      ],
    );
  }

  // ==================== AUDIO PASS (DAC / SIGNAL PATH) ====================
  Widget _buildAudioPass(BuildContext context) {
    final fx = ref.watch(spatialFxProvider);
    final eq = ref.watch(equalizerProvider);
    final activeEffects = [
      if (eq.enabled) 'Equalizer (10 bands)',
      if (fx.spatial3dEnabled) '3D Spatial',
      if (fx.reverbEnabled) 'Reverb',
      if (fx.eightDEnabled) '8D Audio',
      if (fx.dolbyAtmosEnabled) 'Dolby Atmos',
      if (fx.monoEnabled) 'Mono',
    ];

    Widget row(String label, String value) {
      return Padding(
        padding: const EdgeInsets.symmetric(vertical: 8),
        child: Row(
          children: [
            SizedBox(width: 96, child: Text(label, style: const TextStyle(color: _muted, fontSize: 12.5))),
            Expanded(child: Text(value, style: const TextStyle(color: Colors.white, fontSize: 12.5, fontWeight: FontWeight.w600))),
          ],
        ),
      );
    }

    return ListView(
      key: const ValueKey('audiopass'),
      padding: const EdgeInsets.fromLTRB(16, 12, 16, 32),
      children: [
        Row(
          children: [
            _circleBack(() => setState(() => _page = _LabPage.hub)),
            const SizedBox(width: 12),
            const Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text("DAC's & Signal Path", style: TextStyle(color: Colors.white, fontSize: 19, fontWeight: FontWeight.w800)),
                Text('Not connected', style: TextStyle(color: _muted, fontSize: 12)),
              ],
            ),
          ],
        ),
        const SizedBox(height: 16),
        Container(
          padding: const EdgeInsets.all(16),
          decoration: BoxDecoration(color: _card, borderRadius: BorderRadius.circular(24), border: Border.all(color: _border)),
          child: Column(
            children: [
              Row(
                children: [
                  const Expanded(child: Text('Use the DAC when connected', style: TextStyle(color: Colors.white, fontWeight: FontWeight.w600))),
                  _whiteToggle(_dacAutoUse, (v) => setState(() => _dacAutoUse = v)),
                ],
              ),
              Row(
                children: [
                  const Expanded(child: Text('Hi-res output (32-bit)', style: TextStyle(color: Colors.white, fontWeight: FontWeight.w600))),
                  _whiteToggle(_hiRes32Bit, (v) => setState(() => _hiRes32Bit = v)),
                ],
              ),
              Row(
                children: [
                  const Expanded(child: Text('Bit-perfect passthrough', style: TextStyle(color: Colors.white, fontWeight: FontWeight.w600))),
                  _whiteToggle(_bitPerfect, (v) {
                    setState(() => _bitPerfect = v);
                    _syncLabDsp();
                  }),
                ],
              ),
            ],
          ),
        ),
        const SizedBox(height: 14),
        Container(
          padding: const EdgeInsets.all(16),
          decoration: BoxDecoration(color: _card, borderRadius: BorderRadius.circular(24), border: Border.all(color: _border)),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: [
                  Text('SIGNAL INTEGRITY', style: TextStyle(color: _muted, fontSize: 11, fontWeight: FontWeight.w700, letterSpacing: 1.0)),
                  Text('85/100', style: TextStyle(color: Color(0xFF4ADE80), fontWeight: FontWeight.w800, fontSize: 13)),
                ],
              ),
              const SizedBox(height: 8),
              row('Path', _bitPerfect ? 'Bit-Perfect Passthrough' : 'Direct Audio Output'),
              row('Source', MonochromeStreamResolver.servers.isNotEmpty
                  ? 'FLAC (Monochrome) → 320k AAC'
                  : '320 kbps AAC / Opus'),
              row('Resampling', _bitPerfect ? 'Bypassed' : '48 kHz Float'),
              row('Effects', _bitPerfect
                  ? 'Bypassed (Bit-Perfect)'
                  : (activeEffects.isEmpty ? 'Bypassed (clean)' : activeEffects.join(', '))),
              row('Limiter', _bitPerfect ? 'Bypassed' : 'Active (peak safe)'),
              Builder(builder: (_) {
                final t = RustSoftifyAudioPlayer.activeInstance?.getTelemetry();
                final bpm = (t?['bpm'] as num?)?.toDouble() ?? 0.0;
                final vocal = ((t?['vocal'] as num?)?.toDouble() ?? 0.0) * 100.0;
                return row(
                  'Live Analysis',
                  bpm > 40 ? '${bpm.toStringAsFixed(0)} BPM · ${vocal.toStringAsFixed(0)}% vocal' : 'Listening…',
                );
              }),
            ],
          ),
        ),
        const SizedBox(height: 14),
        _buildMonochromeServersCard(),
      ],
    );
  }

  Widget _buildMonochromeServersCard() {
    final servers = MonochromeStreamResolver.servers;
    (String, Color) statusBadge(MonochromeServerStatus s) => switch (s) {
          MonochromeServerStatus.checking => ('Checking…', _muted),
          MonochromeServerStatus.reachable => ('Reachable', const Color(0xFF4ADE80)),
          MonochromeServerStatus.authRequired => ('Verification req.', const Color(0xFFFACC15)),
          MonochromeServerStatus.rateLimited => ('Rate limited', const Color(0xFFFB923C)),
          MonochromeServerStatus.unreachable => ('Unreachable', const Color(0xFFFB7185)),
          MonochromeServerStatus.unknown => ('Tap to test', _muted),
        };

    return Container(
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(color: _card, borderRadius: BorderRadius.circular(24), border: Border.all(color: _border)),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              const Text(
                'FLAC SERVERS (MONOCHROME)',
                style: TextStyle(color: _muted, fontSize: 11, fontWeight: FontWeight.w700, letterSpacing: 1.0),
              ),
              Text(
                servers.isEmpty ? 'Off' : '${servers.length} active',
                style: TextStyle(
                  color: servers.isEmpty ? _muted : const Color(0xFF4ADE80),
                  fontSize: 11.5,
                  fontWeight: FontWeight.w700,
                ),
              ),
            ],
          ),
          const SizedBox(height: 6),
          const Text(
            'Add a community or self-hosted Conductor v2, Streamer, or Relay server URL. Tried #1 above JioSaavn; falls back automatically if unavailable or gated.',
            style: TextStyle(color: _muted, fontSize: 12, height: 1.35),
          ),
          const SizedBox(height: 12),
          Row(
            children: [
              Expanded(
                child: TextField(
                  controller: _monochromeUrlCtrl,
                  onSubmitted: (_) => _addMonochromeServer(),
                  style: const TextStyle(color: Colors.white, fontSize: 13),
                  decoration: InputDecoration(
                    hintText: 'https://your-monochrome-server',
                    hintStyle: const TextStyle(color: _muted),
                    filled: true,
                    fillColor: _well,
                    contentPadding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
                    border: OutlineInputBorder(
                      borderRadius: BorderRadius.circular(18),
                      borderSide: const BorderSide(color: _border),
                    ),
                    enabledBorder: OutlineInputBorder(
                      borderRadius: BorderRadius.circular(18),
                      borderSide: const BorderSide(color: _border),
                    ),
                  ),
                ),
              ),
              const SizedBox(width: 8),
              ElevatedButton(
                onPressed: _addMonochromeServer,
                style: ElevatedButton.styleFrom(
                  backgroundColor: Colors.white,
                  foregroundColor: Colors.black,
                  shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(18)),
                  padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
                ),
                child: const Text('Add', style: TextStyle(fontWeight: FontWeight.w800)),
              ),
            ],
          ),
          if (servers.isNotEmpty) ...[
            const SizedBox(height: 10),
            for (final url in servers)
              Container(
                margin: const EdgeInsets.only(top: 6),
                padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
                decoration: BoxDecoration(
                  color: _well,
                  borderRadius: BorderRadius.circular(14),
                  border: Border.all(color: _border),
                ),
                child: Row(
                  children: [
                    Expanded(
                      child: InkWell(
                        onTap: () => _probeMonochromeServer(url),
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              url,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: const TextStyle(color: Colors.white, fontSize: 12.5, fontWeight: FontWeight.w600),
                            ),
                            const SizedBox(height: 2),
                            Builder(builder: (_) {
                              final (label, color) = statusBadge(_serverStatuses[url] ?? MonochromeServerStatus.unknown);
                              return Text(label, style: TextStyle(color: color, fontSize: 11, fontWeight: FontWeight.w600));
                            }),
                          ],
                        ),
                      ),
                    ),
                    IconButton(
                      icon: const Icon(Icons.refresh_rounded, color: Colors.white54, size: 18),
                      tooltip: 'Test server',
                      onPressed: () => _probeMonochromeServer(url),
                    ),
                    IconButton(
                      icon: const Icon(Icons.delete_outline_rounded, color: Color(0xFFFB7185), size: 18),
                      tooltip: 'Remove',
                      onPressed: () {
                        final next = [...servers]..remove(url);
                        _serverStatuses.remove(url);
                        _saveMonochromeServers(next);
                      },
                    ),
                  ],
                ),
              ),
          ],
        ],
      ),
    );
  }

  Widget _speedChip(String label, double hz, double current, ValueChanged<double> onSelect) {
    final active = (current - hz).abs() < 0.03;
    return Expanded(
      child: GestureDetector(
        onTap: () => onSelect(hz),
        child: Container(
          padding: const EdgeInsets.symmetric(vertical: 7),
          alignment: Alignment.center,
          decoration: BoxDecoration(
            color: active ? Colors.white : _well,
            borderRadius: BorderRadius.circular(16),
          ),
          child: Text(
            label,
            style: TextStyle(
              color: active ? Colors.black : Colors.white,
              fontWeight: FontWeight.w700,
              fontSize: 12,
            ),
          ),
        ),
      ),
    );
  }
}

class _EightDRadar extends StatefulWidget {
  final bool enabled;
  final double speedHz;
  const _EightDRadar({required this.enabled, required this.speedHz});

  @override
  State<_EightDRadar> createState() => _EightDRadarState();
}

class _EightDRadarState extends State<_EightDRadar> with SingleTickerProviderStateMixin {
  late final AnimationController _ctrl;

  @override
  void initState() {
    super.initState();
    _ctrl = AnimationController(vsync: this, duration: const Duration(seconds: 6));
    if (widget.enabled) _ctrl.repeat();
  }

  @override
  void didUpdateWidget(covariant _EightDRadar old) {
    super.didUpdateWidget(old);
    final ms = (1000 / widget.speedHz.clamp(0.08, 0.5)).round();
    _ctrl.duration = Duration(milliseconds: ms);
    if (widget.enabled) {
      if (!_ctrl.isAnimating) _ctrl.repeat();
    } else {
      _ctrl.stop();
    }
  }

  @override
  void dispose() {
    _ctrl.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return SizedBox(
      height: 118,
      child: Center(
        child: AnimatedBuilder(
          animation: _ctrl,
          builder: (_, __) => CustomPaint(
            size: const Size(118, 118),
            painter: _RadarPainter(angle: _ctrl.value * 2 * math.pi, active: widget.enabled),
          ),
        ),
      ),
    );
  }
}

class _RadarPainter extends CustomPainter {
  final double angle;
  final bool active;
  _RadarPainter({required this.angle, required this.active});

  @override
  void paint(Canvas canvas, Size size) {
    final center = Offset(size.width / 2, size.height / 2);
    final r = size.width / 2 - 12;
    canvas.drawCircle(center, r, Paint()..color = Colors.white12..style = PaintingStyle.stroke..strokeWidth = 1.2);
    canvas.drawCircle(center, r * 0.62, Paint()..color = const Color(0x0DFFFFFF)..style = PaintingStyle.stroke..strokeWidth = 1.0);
    // Subtle crosshairs
    final cross = Paint()..color = const Color(0x0DFFFFFF)..strokeWidth = 1.0;
    canvas.drawLine(Offset(center.dx - r, center.dy), Offset(center.dx + r, center.dy), cross);
    canvas.drawLine(Offset(center.dx, center.dy - r), Offset(center.dx, center.dy + r), cross);

    // Glowing trail arc when active
    if (active) {
      canvas.drawArc(
        Rect.fromCircle(center: center, radius: r),
        angle - 0.9,
        0.9,
        false,
        Paint()
          ..color = Colors.white.withValues(alpha: 0.45)
          ..style = PaintingStyle.stroke
          ..strokeWidth = 2.6
          ..strokeCap = StrokeCap.round,
      );
    }

    // Center listener head circle
    canvas.drawCircle(center, 15, Paint()..color = const Color(0xFF1D1D20));
    canvas.drawCircle(center, 15, Paint()..color = Colors.white12..style = PaintingStyle.stroke..strokeWidth = 1.0);
    canvas.drawCircle(center, 3.8, Paint()..color = Colors.white70);

    final orb = Offset(center.dx + math.cos(angle) * r, center.dy + math.sin(angle) * r);
    if (active) {
      canvas.drawCircle(orb, 10, Paint()..color = Colors.white.withValues(alpha: 0.22));
    }
    canvas.drawCircle(orb, 5.0, Paint()..color = active ? Colors.white : Colors.white38);
  }

  @override
  bool shouldRepaint(covariant _RadarPainter old) => old.angle != angle || old.active != active;
}

class _SignalDecor extends CustomPainter {
  @override
  void paint(Canvas canvas, Size size) {
    final p = Paint()
      ..color = const Color(0xFFF5D08A).withValues(alpha: 0.22)
      ..strokeWidth = 2.5
      ..style = PaintingStyle.stroke;
    final y = size.height / 2;
    canvas.drawLine(Offset(size.width * 0.58, y), Offset(size.width * 0.94, y), p);
    for (int i = 0; i < 4; i++) {
      canvas.drawCircle(Offset(size.width * (0.62 + i * 0.095), y), 4.5, Paint()..color = const Color(0xFFF5D08A).withValues(alpha: 0.40));
    }
  }

  @override
  bool shouldRepaint(covariant CustomPainter oldDelegate) => false;
}

class _EqCurvePainter extends CustomPainter {
  final List<double> gains;
  final int selectedIndex;
  final List<Color> colors;

  _EqCurvePainter({required this.gains, required this.selectedIndex, required this.colors});

  @override
  void paint(Canvas canvas, Size size) {
    final gridPaint = Paint()
      ..color = const Color(0x14FFFFFF)
      ..strokeWidth = 1;
    for (int i = 0; i <= 4; i++) {
      final y = size.height * i / 4;
      canvas.drawLine(Offset(0, y), Offset(size.width, y), gridPaint);
    }
    final pts = <Offset>[];
    for (int i = 0; i < 10; i++) {
      final x = (i / 9) * (size.width - 16) + 8;
      final g = (i < gains.length ? gains[i] : 0.0).clamp(-12.0, 12.0);
      final y = ((12.0 - g) / 24.0) * size.height;
      pts.add(Offset(x, y));
    }
    final path = Path()..moveTo(pts.first.dx, pts.first.dy);
    for (int i = 0; i < pts.length - 1; i++) {
      final p0 = pts[i];
      final p1 = pts[i + 1];
      final cx = (p0.dx + p1.dx) / 2;
      path.cubicTo(cx, p0.dy, cx, p1.dy, p1.dx, p1.dy);
    }
    final linePaint = Paint()
      ..color = Colors.white
      ..style = PaintingStyle.stroke
      ..strokeWidth = 2.6;
    canvas.drawPath(path, linePaint);

    for (int i = 0; i < pts.length; i++) {
      final r = i == selectedIndex ? 8.5 : 5.5;
      if (i == selectedIndex) {
        canvas.drawCircle(pts[i], 14, Paint()..color = colors[i].withValues(alpha: 0.28));
      }
      canvas.drawCircle(pts[i], r, Paint()..color = colors[i]);
    }
  }

  @override
  bool shouldRepaint(covariant _EqCurvePainter old) => true;
}

class _CubeRoomPainter extends CustomPainter {
  final bool active;
  _CubeRoomPainter({required this.active});

  @override
  void paint(Canvas canvas, Size size) {
    final p = Paint()
      ..color = active ? Colors.white38 : Colors.white24
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1.0;
    final dropP = Paint()
      ..color = Colors.white12
      ..strokeWidth = 0.8;
    final cx = size.width / 2;
    final cy = size.height / 2;
    final w = math.min(size.width * 0.56, 150.0);
    final h = math.min(size.height * 0.52, 68.0);
    final f = Rect.fromCenter(center: Offset(cx - 12, cy + 8), width: w, height: h);
    final b = Rect.fromCenter(center: Offset(cx + 12, cy - 8), width: w * 0.84, height: h * 0.84);
    canvas.drawRect(f, p);
    canvas.drawRect(b, p);
    canvas.drawLine(f.topLeft, b.topLeft, p);
    canvas.drawLine(f.topRight, b.topRight, p);
    canvas.drawLine(f.bottomLeft, b.bottomLeft, p);
    canvas.drawLine(f.bottomRight, b.bottomRight, p);

    final nodes = <(Offset, Color)>[
      (Offset(cx - w * 0.28, cy - 6), const Color(0xFF38BDF8)),
      (Offset(cx - w * 0.14, cy + h * 0.30), const Color(0xFFFACC15)),
      (Offset(cx + w * 0.22, cy - 10), const Color(0xFF4ADE80)),
      (Offset(cx + 2, cy + 2), Colors.white),
      (Offset(cx + 14, cy - h * 0.28), const Color(0xFFF472B6)),
    ];
    for (final n in nodes) {
      final floorY = f.bottom - 6;
      canvas.drawLine(n.$1, Offset(n.$1.dx, floorY), dropP);
      canvas.drawCircle(Offset(n.$1.dx, floorY), 4, Paint()..color = n.$2.withValues(alpha: 0.18));
      if (active) {
        canvas.drawCircle(n.$1, 9, Paint()..color = n.$2.withValues(alpha: 0.28));
      }
      canvas.drawCircle(n.$1, 4.2, Paint()..color = n.$2);
    }
  }

  @override
  bool shouldRepaint(covariant _CubeRoomPainter old) => old.active != active;
}

class _BarsDecor extends CustomPainter {
  @override
  void paint(Canvas canvas, Size size) {
    final p = Paint()
      ..color = const Color(0xFF5D8E4A).withValues(alpha: 0.55)
      ..strokeWidth = 10
      ..strokeCap = StrokeCap.round;
    canvas.drawLine(Offset(size.width * 0.72, -10), Offset(size.width * 0.60, 44), p);
    canvas.drawLine(Offset(size.width * 0.86, -10), Offset(size.width * 0.68, 66), p);
    canvas.drawLine(Offset(size.width * 0.98, 4), Offset(size.width * 0.82, 58), p);
  }

  @override
  bool shouldRepaint(covariant CustomPainter oldDelegate) => false;
}

class _TriangleDecor extends CustomPainter {
  @override
  void paint(Canvas canvas, Size size) {
    final path = Path()
      ..moveTo(size.width * 0.65, size.height * 0.25)
      ..lineTo(size.width * 1.05, size.height * 0.12)
      ..lineTo(size.width * 0.85, size.height * 1.02)
      ..close();
    canvas.drawPath(path, Paint()..color = const Color(0xFF5E548E).withValues(alpha: 0.40));
  }

  @override
  bool shouldRepaint(covariant CustomPainter oldDelegate) => false;
}

class _WaveformDecor extends CustomPainter {
  @override
  void paint(Canvas canvas, Size size) {
    final p = Paint()
      ..color = const Color(0xFF4F7C82).withValues(alpha: 0.45)
      ..strokeWidth = 4
      ..strokeCap = StrokeCap.round;
    for (int i = 0; i < 12; i++) {
      final x = size.width * 0.56 + i * 11;
      final h = 14 + (math.sin(i * 0.8).abs() * 38);
      canvas.drawLine(Offset(x, size.height / 2 - h / 2), Offset(x, size.height / 2 + h / 2), p);
    }
  }

  @override
  bool shouldRepaint(covariant CustomPainter oldDelegate) => false;
}
