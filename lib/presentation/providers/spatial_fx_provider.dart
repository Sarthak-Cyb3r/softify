import 'dart:io';

import 'package:drift/drift.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/native/softify_rust_core.dart';
import '../../data/database/app_database.dart';
import '../../data/player/linux_audio_backend.dart';
import '../../data/player/rust_audio_player.dart';
import 'player_providers.dart';

class SpatialFxState {
  final bool reverbEnabled;
  final double reverbMix;
  final bool eightDEnabled;
  final double eightDSpeedHz;
  final double eightDDepth;
  final bool dolbyAtmosEnabled;
  final bool spatial3dEnabled;
  final double spatial3dWidth;
  final bool monoEnabled;

  const SpatialFxState({
    this.reverbEnabled = false,
    this.reverbMix = 0.35,
    this.eightDEnabled = false,
    this.eightDSpeedHz = 0.18,
    this.eightDDepth = 0.9,
    this.dolbyAtmosEnabled = false,
    this.spatial3dEnabled = false,
    this.spatial3dWidth = 0.65,
    this.monoEnabled = false,
  });

  SpatialFxState copyWith({
    bool? reverbEnabled,
    double? reverbMix,
    bool? eightDEnabled,
    double? eightDSpeedHz,
    double? eightDDepth,
    bool? dolbyAtmosEnabled,
    bool? spatial3dEnabled,
    double? spatial3dWidth,
    bool? monoEnabled,
  }) {
    return SpatialFxState(
      reverbEnabled: reverbEnabled ?? this.reverbEnabled,
      reverbMix: reverbMix ?? this.reverbMix,
      eightDEnabled: eightDEnabled ?? this.eightDEnabled,
      eightDSpeedHz: eightDSpeedHz ?? this.eightDSpeedHz,
      eightDDepth: eightDDepth ?? this.eightDDepth,
      dolbyAtmosEnabled: dolbyAtmosEnabled ?? this.dolbyAtmosEnabled,
      spatial3dEnabled: spatial3dEnabled ?? this.spatial3dEnabled,
      spatial3dWidth: spatial3dWidth ?? this.spatial3dWidth,
      monoEnabled: monoEnabled ?? this.monoEnabled,
    );
  }
}

final spatialFxProvider =
    StateNotifierProvider<SpatialFxNotifier, SpatialFxState>((ref) {
  final db = ref.watch(databaseProvider);
  return SpatialFxNotifier(db: db);
});

class SpatialFxNotifier extends StateNotifier<SpatialFxState> {
  final AppDatabase _db;

  SpatialFxNotifier({required AppDatabase db})
      : _db = db,
        super(const SpatialFxState()) {
    _load();
  }

  Future<void> _load() async {
    try {
      final rows = await (_db.select(_db.settings)
            ..where((t) => t.key.like('spatial_%')))
          .get();
      final map = {for (final r in rows) r.key: r.value};
      state = SpatialFxState(
        reverbEnabled: map['spatial_reverb_enabled'] == 'true',
        reverbMix: double.tryParse(map['spatial_reverb_mix'] ?? '') ?? 0.35,
        eightDEnabled: map['spatial_8d_enabled'] == 'true',
        eightDSpeedHz: double.tryParse(map['spatial_8d_speed'] ?? '') ?? 0.18,
        eightDDepth: double.tryParse(map['spatial_8d_depth'] ?? '') ?? 0.9,
        dolbyAtmosEnabled: map['spatial_atmos_enabled'] == 'true',
        spatial3dEnabled: map['spatial_3d_enabled'] == 'true',
        spatial3dWidth: double.tryParse(map['spatial_3d_width'] ?? '') ?? 0.65,
        monoEnabled: map['spatial_mono_enabled'] == 'true',
      );
      await _apply();
    } catch (_) {}
  }

  Future<void> _save(String key, String value) async {
    await _db.into(_db.settings).insertOnConflictUpdate(
          SettingRow(key: key, value: value),
        );
  }

  Future<void> _apply() async {
    final rustPlayer = RustSoftifyAudioPlayer.activeInstance;
    if (rustPlayer != null) {
      rustPlayer.setSpatialConfig(
        wideningEnabled: state.spatial3dEnabled || state.dolbyAtmosEnabled,
        widening3dPct: (state.spatial3dWidth * 100).round(),
        eightDEnabled: state.eightDEnabled,
        eightDSpeedHz: state.eightDSpeedHz,
        eightDDepthPct: (state.eightDDepth * 100).round(),
        reverbEnabled: state.reverbEnabled,
        reverbMixPct: (state.reverbMix * 100).round(),
        reverbRoomPct: state.dolbyAtmosEnabled ? 72 : 55,
        reverbDampPct: 45,
        monoEnabled: state.monoEnabled,
      );
      return;
    }
    final rust = SoftifyRustCore.instance;
    if (rust.isAvailable) {
      rust.setSpatialConfig(
        wideningEnabled: state.spatial3dEnabled || state.dolbyAtmosEnabled,
        widening3dPct: (state.spatial3dWidth * 100).round(),
        eightDEnabled: state.eightDEnabled,
        eightDSpeedHz: state.eightDSpeedHz,
        eightDDepthPct: (state.eightDDepth * 100).round(),
        reverbEnabled: state.reverbEnabled,
        reverbMixPct: (state.reverbMix * 100).round(),
        reverbRoomPct: state.dolbyAtmosEnabled ? 72 : 55,
        reverbDampPct: 45,
        monoEnabled: state.monoEnabled,
      );
    }
    if (Platform.isLinux) {
      await SoftifyLinuxAudioBackend.applySpatialFx(
        reverbEnabled: state.reverbEnabled,
        reverbMix: state.reverbMix,
        eightDEnabled: state.eightDEnabled,
        eightDSpeedHz: state.eightDSpeedHz,
        eightDDepth: state.eightDDepth,
        dolbyAtmosEnabled: state.dolbyAtmosEnabled,
        spatial3dEnabled: state.spatial3dEnabled,
        spatial3dWidth: state.spatial3dWidth,
        monoEnabled: state.monoEnabled,
      );
    }
  }

  Future<void> update(SpatialFxState next) async {
    state = next;
    await _apply();
    await Future.wait([
      _save('spatial_reverb_enabled', next.reverbEnabled.toString()),
      _save('spatial_reverb_mix', next.reverbMix.toStringAsFixed(2)),
      _save('spatial_8d_enabled', next.eightDEnabled.toString()),
      _save('spatial_8d_speed', next.eightDSpeedHz.toStringAsFixed(2)),
      _save('spatial_8d_depth', next.eightDDepth.toStringAsFixed(2)),
      _save('spatial_atmos_enabled', next.dolbyAtmosEnabled.toString()),
      _save('spatial_3d_enabled', next.spatial3dEnabled.toString()),
      _save('spatial_3d_width', next.spatial3dWidth.toStringAsFixed(2)),
      _save('spatial_mono_enabled', next.monoEnabled.toString()),
    ]);
  }
}
