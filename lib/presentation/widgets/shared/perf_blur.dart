import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/widgets.dart';

/// Skips `BackdropFilter` GPU readback (`glReadPixels`) on constrained Linux/Windows
/// desktop compositors while keeping full glass blur on Android/iOS.
class PerfBackdropBlur extends StatelessWidget {
  final double sigmaX;
  final double sigmaY;
  final Widget child;

  const PerfBackdropBlur({
    super.key,
    required this.sigmaX,
    required this.sigmaY,
    required this.child,
  });

  static bool get supportsBlur => !(Platform.isLinux || Platform.isWindows);

  @override
  Widget build(BuildContext context) {
    if (!supportsBlur) return child;
    return BackdropFilter(
      filter: ui.ImageFilter.blur(sigmaX: sigmaX, sigmaY: sigmaY),
      child: child,
    );
  }
}
