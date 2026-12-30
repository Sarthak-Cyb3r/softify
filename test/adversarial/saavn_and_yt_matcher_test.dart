import 'package:flutter_test/flutter_test.dart';
import 'package:softify/data/resolvers/adaptive_client_health.dart';
import 'package:softify/services/interop/redomi_track_matcher.dart';

void main() {
  group('RedomiTrackMatcher adversarial cases', () {
    test('rejects Jeena Jeena remixes and DJ edits', () {
      expect(
        RedomiTrackMatcher.scoreRaw(
          targetTitle: 'Jeena Jeena',
          targetArtist: 'Sachin-Jigar, Atif Aslam',
          targetDuration: const Duration(milliseconds: 228969),
          targetAlbum: 'Badlapur',
          candTitle: 'Jeena Jeena (Bannet Dosanjh Remix)',
          candArtist: 'Sachin-Jigar, Bannet Dosanjh',
          candDuration: const Duration(seconds: 229),
          candAlbum: 'Jeena Jeena (Bannet Dosanjh Remix)',
        ),
        lessThan(0.62),
      );
    });

    test('rejects Prince vs Veer-Zaara Tere Liye collision', () {
      expect(
        RedomiTrackMatcher.scoreRaw(
          targetTitle: 'Tere Liye',
          targetArtist: 'Sachin Gupta, Atif Aslam, Shreya Ghoshal',
          targetDuration: const Duration(milliseconds: 279826),
          targetAlbum: 'Prince',
          candTitle: 'Tere Liye',
          candArtist: 'Lata Mangeshkar, Roop Kumar Rathod',
          candDuration: const Duration(seconds: 331),
          candAlbum: 'Veer-Zaara',
        ),
        lessThan(0.50),
      );
    });

    test('rejects Chhod Diya wrong movie and Kahani Suno slowed cover', () {
      expect(
        RedomiTrackMatcher.scoreRaw(
          targetTitle: 'Chhod Diya',
          targetArtist: 'Shad Saif, Rajan Jadhav',
          targetDuration: const Duration(seconds: 215),
          candTitle: 'Chhod Diya',
          candArtist: 'Arijit Singh',
          candDuration: const Duration(seconds: 319),
          candAlbum: 'Baazaar',
        ),
        lessThan(0.50),
      );
      expect(
        RedomiTrackMatcher.scoreRaw(
          targetTitle: 'Kahani Suno 2.0',
          targetArtist: 'Kaiffi Khalil',
          targetDuration: const Duration(milliseconds: 155846),
          candTitle: 'Kahani Suno 2.0 (feat. Kaifi Khalil) (Slowed and Reverbed)',
          candArtist: 'Arian opu',
          candDuration: const Duration(seconds: 202),
        ),
        lessThan(0.62),
      );
    });

    test('accepts authentic original release with minor punctuation differences', () {
      expect(
        RedomiTrackMatcher.scoreRaw(
          targetTitle: 'Jeena Jeena',
          targetArtist: 'Sachin-Jigar, Atif Aslam',
          targetDuration: const Duration(milliseconds: 228969),
          targetAlbum: 'Badlapur (Original Motion Picture Soundtrack)',
          candTitle: 'Jeena Jeena',
          candArtist: 'Sachin-Jigar & Atif Aslam',
          candDuration: const Duration(seconds: 229),
          candAlbum: 'Badlapur',
        ),
        greaterThanOrEqualTo(0.78),
      );
    });
  });

  group('AdaptiveClientHealth', () {
    test('demotes repeatedly failing clients below healthy ones', () {
      final health = AdaptiveClientHealth.instance;
      health.recordFailure('VISIONOS', loginRequired: true);
      health.recordSuccess('ANDROID', const Duration(milliseconds: 150));
      final ordered = health.orderClients(['VISIONOS', 'ANDROID', 'IOS']);
      expect(ordered.first, 'ANDROID');
      expect(ordered.last, 'VISIONOS');
    });
  });
}
