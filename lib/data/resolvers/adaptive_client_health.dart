import 'dart:convert';
import 'dart:ffi';
import 'dart:math' as math;

import 'package:ffi/ffi.dart';

import '../../core/native/rust_engines_ffi.dart';

/// EWMA latency + success-rate health tracker with exponential-backoff circuit breaking
/// across InnerTube clients, inspired by Mochy's `AdaptiveClientHealth` (`mochypck`, GPL-3.0).
///
/// Failing or bot-checked (`LOGIN_REQUIRED`) clients automatically drop to the back of the
/// resolution order while fast, healthy clients rise to the front.
class AdaptiveClientHealth {
  AdaptiveClientHealth._();
  static final AdaptiveClientHealth instance = AdaptiveClientHealth._();

  final Map<String, _ClientStats> _stats = {};

  /// Returns [clients] ordered best-health-first, skipping any client currently in cooldown
  /// (unless every client is cooling down, in which case returns the one expiring soonest).
  List<String> orderClients(List<String> clients) {
    final ffi = RustEnginesFfi.instance..ensureLoaded();
    final fn = ffi.orderClients;
    final freeStr = ffi.freeString;
    if (fn != null && freeStr != null) {
      final inPtr = jsonEncode(clients).toNativeUtf8();
      final outPtr = fn(inPtr);
      calloc.free(inPtr);
      if (outPtr != nullptr) {
        try {
          final decoded = jsonDecode(outPtr.toDartString());
          if (decoded is List) return decoded.map((e) => e.toString()).toList();
        } catch (_) {} finally {
          freeStr(outPtr);
        }
      }
    }

    final now = DateTime.now();
    final healthy = <String>[];
    final cooling = <String>[];

    for (final c in clients) {
      final st = _stats[c];
      if (st != null && st.cooldownUntil != null && now.isBefore(st.cooldownUntil!)) {
        cooling.add(c);
      } else {
        healthy.add(c);
      }
    }

    healthy.sort((a, b) {
      final sa = _score(a, clients.indexOf(a));
      final sb = _score(b, clients.indexOf(b));
      return sb.compareTo(sa);
    });

    if (healthy.isNotEmpty) return [...healthy, ...cooling];

    cooling.sort((a, b) {
      final da = _stats[a]?.cooldownUntil ?? now;
      final db = _stats[b]?.cooldownUntil ?? now;
      return da.compareTo(db);
    });
    return cooling;
  }

  void recordSuccess(String client, Duration latency) {
    final ffi = RustEnginesFfi.instance..ensureLoaded();
    final fn = ffi.recordClient;
    if (fn != null) {
      final cPtr = client.toNativeUtf8();
      try {
        fn(cPtr, true, latency.inMilliseconds.clamp(0, 60000), false);
      } finally {
        calloc.free(cPtr);
      }
      return;
    }

    final st = _stats.putIfAbsent(client, _ClientStats.new);
    final ms = latency.inMilliseconds.clamp(20, 15000).toDouble();
    st.ewmaLatencyMs = st.samples == 0 ? ms : st.ewmaLatencyMs * 0.72 + ms * 0.28;
    st.ewmaSuccess = st.samples == 0 ? 1.0 : st.ewmaSuccess * 0.75 + 0.25;
    st.consecutiveFailures = 0;
    st.cooldownUntil = null;
    st.samples++;
  }

  void recordFailure(String client, {bool loginRequired = false}) {
    final ffi = RustEnginesFfi.instance..ensureLoaded();
    final fn = ffi.recordClient;
    if (fn != null) {
      final cPtr = client.toNativeUtf8();
      try {
        fn(cPtr, false, 0, loginRequired);
      } finally {
        calloc.free(cPtr);
      }
      return;
    }

    final st = _stats.putIfAbsent(client, _ClientStats.new);
    st.ewmaSuccess = st.samples == 0 ? 0.0 : st.ewmaSuccess * 0.70;
    st.consecutiveFailures++;
    st.samples++;

    // Bot-check / LOGIN_REQUIRED triggers a stiffer penalty so we stop hammering it.
    final baseSec = loginRequired ? 45 : 15;
    final backoffSec = math.min(600, baseSec * (1 << math.min(4, st.consecutiveFailures - 1)));
    st.cooldownUntil = DateTime.now().add(Duration(seconds: backoffSec));
  }

  double _score(String client, int defaultRank) {
    final st = _stats[client];
    final priorBoost = (10 - defaultRank).clamp(0, 10) * 0.02;
    if (st == null || st.samples == 0) return 0.75 + priorBoost;
    final latencyFactor = (1.0 - (st.ewmaLatencyMs / 6000.0)).clamp(0.15, 1.0);
    return 0.72 * st.ewmaSuccess + 0.28 * latencyFactor + priorBoost;
  }

  void reset() => _stats.clear();
}

class _ClientStats {
  double ewmaLatencyMs = 800.0;
  double ewmaSuccess = 0.8;
  int consecutiveFailures = 0;
  int samples = 0;
  DateTime? cooldownUntil;
}
