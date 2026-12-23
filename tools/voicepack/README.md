# Navigation voice pack

Source archive: `alpine_navigation_voicepack_10clips.zip`.

Both GitHub Actions builds extract its ten Ogg Opus clips into `app/src/main/res/raw` as `nav_*.ogg` before compiling. The Car build consumes the same ALPINAV source and resources through `car/alpinavi`.

| Clip | Use |
|---|---|
| `start` | Route-start announcement |
| `go_straight` | Continue straight |
| `prepare_turn_left/right` | Advance notice for ordinary left/right turns |
| `turn_left/right` | Countdown-stage left/right turn prompt |
| `keep_left/right` | Slight-left/slight-right guidance |
| `prepare_exit_left/right` | Highway off-ramp approach |

The pack has no standalone number, ETA, toll-fare, destination-name, or landmark-name clips. Those dynamic parts continue to use the existing Japanese TTS, while the supplied prerecorded clips replace supported maneuver phrases. Route thresholds, trigger IDs, and countdown timing remain unchanged.
