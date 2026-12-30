import 'dart:async';
import 'dart:io';
import 'dart:math' as math;

import 'package:path/path.dart' as p;
import 'package:path_provider/path_provider.dart';

import '../core/native/rust_engines_ffi.dart';

class DeepMixModelSpec {
  final String fileName;
  final int expectedBytes;
  final String rawUrl;

  const DeepMixModelSpec({
    required this.fileName,
    required this.expectedBytes,
    required this.rawUrl,
  });
}

enum DeepMixModelState { notDownloaded, downloading, ready, error }

/// On-demand manager for the 3 MIT-licensed quantized INT8 ONNX models used by
/// `mochy-deepmix` (https://github.com/realidkroo/mochy-deepmix):
/// - `beats_front.onnx` (3.28 MB) — CPJKU Beat This! small (MIT)
/// - `beats_main.onnx` (2.65 MB) — CPJKU Beat This! small (MIT)
/// - `voice.onnx` (6.48 MB) — Open-Unmix UMX-HQ vocals only (MIT)
///
/// Models are fetched on demand into app support storage (`deepmix/`) so the base
/// APK / Linux tar.gz stays lean (+0 MB bloat unless the user opts in).
class DeepMixModelService {
  DeepMixModelService._();
  static final DeepMixModelService instance = DeepMixModelService._();

  static const int sampleRate = 22050;
  static const double framesPerSecond = 50.0;

  static const String _rawBase =
      'https://raw.githubusercontent.com/realidkroo/mochy-deepmix/main/pack/src/main/resources/deepmix';

  static const List<DeepMixModelSpec> models = [
    DeepMixModelSpec(
      fileName: 'beats_front.onnx',
      expectedBytes: 3278784,
      rawUrl: '$_rawBase/beats_front.onnx',
    ),
    DeepMixModelSpec(
      fileName: 'beats_main.onnx',
      expectedBytes: 2651730,
      rawUrl: '$_rawBase/beats_main.onnx',
    ),
    DeepMixModelSpec(
      fileName: 'voice.onnx',
      expectedBytes: 6481721,
      rawUrl: '$_rawBase/voice.onnx',
    ),
  ];

  static int get totalBytes =>
      models.fold<int>(0, (sum, m) => sum + m.expectedBytes);

  /// Beat This! logit calibration executed in Rust (`sfy_deepmix_calibrate_beat`) when available.
  static double calibrateBeatLogit(double logit) {
    final ffi = RustEnginesFfi.instance..ensureLoaded();
    final fn = ffi.calibrateBeat;
    if (fn != null) return fn(logit);
    return 1.0 / (1.0 + math.exp(-((logit - 1.0) / 1.5)));
  }

  /// Vocal clarity smoothing ported from `mochy-deepmix/VoiceEar.kt`:
  /// combines adjacent seconds `(prev + 2*curr + next) / 4 / 0.55` clamped `0..1`.
  static List<double> smoothVocalClarity(List<double> rawShare) {
    if (rawShare.isEmpty) return const [];
    return List<double>.generate(rawShare.length, (i) {
      final prev = rawShare[math.max(0, i - 1)];
      final curr = rawShare[i];
      final next = rawShare[math.min(rawShare.length - 1, i + 1)];
      return (((prev + 2.0 * curr + next) / 4.0) / 0.55).clamp(0.0, 1.0);
    });
  }

  Future<Directory> _modelDir() async {
    final base = await getApplicationSupportDirectory();
    final dir = Directory(p.join(base.path, 'deepmix'));
    if (!await dir.exists()) await dir.create(recursive: true);
    return dir;
  }

  Future<bool> isReady() async {
    try {
      final dir = await _modelDir();
      for (final spec in models) {
        final f = File(p.join(dir.path, spec.fileName));
        if (!await f.exists() || await f.length() < (spec.expectedBytes * 0.9).round()) {
          return false;
        }
      }
      return true;
    } catch (_) {
      return false;
    }
  }

  Future<String?> getModelsDirectoryPath() async {
    if (!await isReady()) return null;
    return (await _modelDir()).path;
  }

  /// Downloads all 3 MIT-licensed INT8 ONNX models sequentially (low memory footprint).
  Future<bool> downloadAll({
    void Function(double progress, String label)? onProgress,
  }) async {
    final client = HttpClient()..connectionTimeout = const Duration(seconds: 15);
    try {
      final dir = await _modelDir();
      var completedBytes = 0;
      final total = totalBytes;

      for (final spec in models) {
        final target = File(p.join(dir.path, spec.fileName));
        if (await target.exists() && await target.length() == spec.expectedBytes) {
          completedBytes += spec.expectedBytes;
          onProgress?.call(completedBytes / total, 'Cached ${spec.fileName}');
          continue;
        }

        final tmp = File('${target.path}.part');
        if (await tmp.exists()) await tmp.delete();

        onProgress?.call(completedBytes / total, 'Downloading ${spec.fileName}…');
        final req = await client
            .getUrl(Uri.parse(spec.rawUrl))
            .timeout(const Duration(seconds: 20));
        req.headers.set('User-Agent', 'Softify/5.0');
        final resp = await req.close().timeout(const Duration(seconds: 30));
        if (resp.statusCode != 200) {
          await resp.drain<void>();
          return false;
        }

        final sink = tmp.openWrite();
        var fileBytes = 0;
        await for (final chunk in resp) {
          sink.add(chunk);
          fileBytes += chunk.length;
          onProgress?.call(
            ((completedBytes + fileBytes) / total).clamp(0.0, 1.0),
            'Downloading ${spec.fileName}…',
          );
        }
        await sink.flush();
        await sink.close();

        if (fileBytes < (spec.expectedBytes * 0.9).round()) {
          await tmp.delete();
          return false;
        }
        if (await target.exists()) await target.delete();
        await tmp.rename(target.path);
        completedBytes += spec.expectedBytes;
      }

      onProgress?.call(1.0, 'Deep Mix models ready');
      return true;
    } catch (_) {
      return false;
    } finally {
      client.close(force: true);
    }
  }

  Future<void> clearModels() async {
    try {
      final dir = await _modelDir();
      if (await dir.exists()) {
        await dir.delete(recursive: true);
      }
    } catch (_) {}
  }
}
