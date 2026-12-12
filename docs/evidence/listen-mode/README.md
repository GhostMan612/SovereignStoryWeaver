# Listen mode evidence

- B160V (`7040016025040287`), debug build `5c3cb71`: Settings > Sleep timer > 15m -> label `Sleep in 15 min` + Off control (`b160v_sleep_timer_armed.png`); Off -> label cleared. The countdown-to-boundary behaviour is covered by the JVM `ListenModeSession` tests; a full 15-minute wait was not run on device.

