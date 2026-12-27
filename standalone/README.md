# Reproduce a CompositionPlayer stall across a cut

This small Java Android app plays three local, generated six-second AVC/AAC clips in one audiovisual sequence using the released Media3 1.11.1 libraries. There are no effects, custom audio processors, third-party UI frameworks, narration, network accesses or permissions. A forwarding sink mutes only this player's output and observes position reads. The two included files have a 30 fps binary frame marker across the top and stereo 48 kHz test tones. The first and third use separate copies of the same file.

Use JDK 17, Gradle 8.14.3, Android SDK 36 and an Android 16 ARM64 emulator with working audio and hardware graphics. Build in this directory with `gradle :app:assembleRelease`. The release variant uses the Android debug signing key. Launch the app in the foreground and keep it visible until it displays Finished. On an emulator with a known serial and AVD name, this script installs the benchmark, launches it and saves only its process logs.

```sh
bash run-emu.sh "$serial" "$avd_name" result.log false app/build/outputs/apk/release/app-release.apk
grep -E ' (block=|end=|invalid=|error=)' result.log
```

The default run creates four fresh players. Each successive player sets `setPerStreamMediaProgressionEnabled` to false, true, true and false, respectively. Playback uses one sequence with all other player options held fixed. The first item is trimmed to 500–4,500 ms of the source. The second keeps 1,000–2,400 ms. The third is untrimmed. The first cut is at 4,000 ms.

Each player starts paused. It seeks to 3,966 ms, 3,500 ms and 3,966 ms in order. At each stop the app checks both player readiness and the paused picture's binary marker. It waits 95 ms, plays for 2.5 seconds, then pauses. The final seek returns to the last outgoing picture after crossing the cut twice. Device and codec scheduling can affect reproduction.

Check lines with `-return end=`. Expected behavior is continued playback beyond the cut. In the failure case the media position stays near 4.1 seconds while play remains requested and the player is in STATE_BUFFERING (2) despite several seconds of buffered media. Compare clock samples in the last second against `-first` and `-cross` on the same player. Reject runs with a seek, picture or player error. The optional trace mode is for a separate instrumented library build only.
