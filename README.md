# Audio output period reproduction

- `standalone.zip` contains the small Java Android test app and generated AVC/AAC inputs. Follow the enclosed README to run the released 1.11.1 comparison. The same APK source was rebuilt against the [1.11.1 ExoPlayer backport](https://github.com/horner/media/commit/51fd68f88078e0a705dda377cd0f850b2a1515fd). Only the ExoPlayer library was replaced.
- `comparison.csv` records three 12-start Android 16 emulator captures and two 12-start Galaxy S26 Ultra captures, including incomplete sampling. Recalculate with `python3 verify.py emu-stock.log emu-fork.log emu-fork-repeat.log galaxy-stock.log galaxy-fork.log`. The app prints the prefix `stock` when internal probes are disabled for either library. The filename identifies the binary. The comparison requires an exact paused frame marker, at least 800 ms of the final second covered and no gap longer than 200 ms. A stall requires a fixed position and continuous buffering through that window.
- `galaxy.csv` and `playback.png` cover the earlier 48 interleaved Android 16 Galaxy S26 Ultra trials on instrumented 1.11.1. Only the 13 mismatches are plotted. The 74 subsequent hardware checks used generated media without Media3 probes and are separate from the CSV.
- `media3-3452.patch` and `verification.txt` apply to AndroidX main at 2cd080ba32f49ea42681763c027dda75ae0a92ff. This revision has a separate test for a period removed during draining. All device-level measurements above use 1.11.1.


## Galaxy confirmation on 27 December 2026

The two standalone APKs used the same generated clips and activity. Google’s release ran first. Only the library changed in the second APK. Both players in each setting of per-stream progression returned to the verified outgoing frame on the first clip at 3,966 ms. The next cut was at 4,000 ms. All first visits and crossing controls advanced. On the return, the original library stopped in BUFFERING at 4,095–4,109 ms with about 7.3 s buffered on all four trials. The patched library reached 6,322–6,344 ms with 68–69 texture updates on each of four trials. No run missed a frame marker or exceeded the sampling threshold. These are repeated measurements on one phone. The earlier interleaved study provides a separate order control.

The traces only cover generated materials in the standalone app. No user draft data, recordings, device identifiers or full device logs are included.

## Reproduce the comparison

[Browse the test app](standalone/) or [download the project](standalone.zip). Follow the [run instructions](standalone/README.md) to establish the stock result first. The app verifies each seek against a frame number encoded in the generated picture.

For the second build, publish just ExoPlayer to a fresh local repository. Use JDK 21 for the Media3 build.

```sh
study=$(mktemp -d)
git clone --depth 1 --branch fix/audio-output-period-1.11.1 https://github.com/horner/media.git "$study/media"
(
  set -eu
  cd "$study/media"
  test "$(git rev-parse HEAD)" = 51fd68f88078e0a705dda377cd0f850b2a1515fd
  ./gradlew --configure-on-demand -PmavenRepo="$study/repo" :lib-exoplayer:publishReleasePublicationToMavenRepository
)
export TEST_MAVEN_REPO="$study/repo"
```

Add this block to the standalone project's `settings.gradle`. Rebuild the app with the same JDK and options used for the stock app. The exclusive repository keeps the other artifacts on the Google release.

```groovy
dependencyResolutionManagement.repositories {
    exclusiveContent {
        forRepository {
            maven { url = uri(System.getenv('TEST_MAVEN_REPO')) }
        }
        filter { includeModule('androidx.media3', 'media3-exoplayer') }
    }
}
```

## Interleaved experiment on the Galaxy

The [48 starts](galaxy.csv) used instrumented 1.11.1 with both single and split sequences. In the baseline arm all six starts with an ID mismatch stalled. In the corrected arm all seven starts with that mismatch advanced. Each arm had 24 starts. These results are separate from the [standalone measurements](comparison.csv).

![Playback position on the 13 starts with different input and output period IDs](playback.png)
