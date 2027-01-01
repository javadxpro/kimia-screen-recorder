# KIMIA UI Overhaul — design system, motion, performance

Date: 2026-12-29. Scope: visual/interaction upgrade of the existing app.
The recording engine (MediaProjection, MediaCodec, audio capture, muxer,
storage) is untouched by this change set except control-plane additions
(countdown phase, auto-stop timer, wake lock, overlay collapse) that do not
add any per-frame work to the capture/encode path.

## 1. Design system (`app/.../ui/KimiaTheme.kt`)

Tokens, all static (allocated once):

| Token group | Contents |
|---|---|
| `KimiaColors` | BgDeep/Bg/BgBottom, Surface/SurfaceRaised, Accent (cyan), AccentDim, Violet, RecordingRed (reserved for active recording), Warning, Success, TextMuted/TextFaint, Outline |
| Brushes | `KimiaBackgroundBrush` (3-stop vertical screen gradient), `KimiaCardBrush` (card fill), `KimiaBorderBrush` (white→cyan→white hairline) |
| `KimiaSpacing` | Screen 20dp, CardPadding 16dp, CardGap 10dp, SectionGap 18dp, ItemGap 8dp |
| `KimiaShapes` | extraSmall 6dp → extraLarge 32dp (shape-based scaling replaces nine-patch: rounded geometry scales losslessly at any size, no slice assets needed) |
| Schemes | Complete dark scheme (default, forced — product identity) + complete light scheme (token parity, previewable via `KimiaTheme(darkTheme = false)`, not user-facing) |

Typography uses the Material 3 type scale; the timer/stats use monospace
tabular figures so digits never jitter.

## 2. Components (`app/.../ui/components/KimiaComponents.kt`)

- `GlassCard` — static vertical-gradient fill + gradient hairline border +
  one soft elevation shadow. **No backdrop blur**: a real blur is a
  full-screen offscreen GPU pass that would compete with the encoder during
  high-FPS captures; translucent fills + gradient borders give the same read
  at one draw call. Clickable variant uses Material `Card(onClick)`.
- `KimiaSectionTitle` — accent-bar section heading (used by Settings and the
  Home recent-recordings strip).
- `CountdownRing` — Canvas progress ring for the pre-record countdown;
  one finite 450ms tween per 1-second tick, idle between ticks.
- `rememberReducedMotion()` — reads the system animator-duration scale;
  when animations are removed by the user, every duration collapses to ~0.
- `rememberKimiaHaptics()` — stable haptic helper.

## 3. Motion system (`KimiaMotion`)

- Press feedback: spring (`MediumBouncy/MediumLow`, stiff `NoBouncy` when
  reduced motion) driving a `graphicsLayer` scale — no layout passes.
- Record-button morph: corner radius animates 50% (circle) → 22% (rounded
  square) + fill color cross-fade on start/stop — one interruptible spring
  per state change, never continuous.
- Recording pulse: the only infinite animation, and it is functional status
  feedback (one alpha value on one border draw, 900ms). Static under
  reduced motion.
- Screen transitions: `AnimatedContent` fade+slide (200/220ms) between
  bottom-nav destinations; instant under reduced motion.
- Haptics: LongPress on record toggle; TextHandleMove ticks on switches,
  countdown/auto-stop chips and bitrate-slider steps (step-debounced).

## 4. Screens

- **Dashboard (Home)**: gradient backdrop, prominent morphing record
  button, status pill, elapsed timer (or countdown ring), glass stat cards,
  last-recording card, and a *Recent recordings* strip (latest 3 files,
  tap → library).
- **Settings**: accent-bar section titles, glass performance card, haptic
  chip rows (countdown 0/3/5s, auto-stop 0–60min), keep-device-awake
  switch, estimated file size including audio bitrate.
- **Recordings**: video thumbnails (MediaMetadataRetriever, first-second
  frame at 192×108, loaded on IO only for visible LazyColumn rows),
  search field, sort chips (Newest/Oldest/Largest/Name), open/share/delete
  with confirmation.
- **Diagnostics**: glass section cards (content unchanged).
- **Floating controls** (service overlay): pre-existing drag preserved;
  added collapse/expand chevron (compact pill = timer only) with 150ms
  rotation, confirm haptics on pause/stop, and a translucent pill
  background drawable. All visibility toggles — zero per-frame cost.

## 5. Performance engineering (what is guaranteed by construction)

- No continuous animations while recording except the functional pulse
  (one alpha draw) — and the overlay/app UI is normally not composed at all
  while the user is in a game.
- Static brushes/shapes: no per-frame allocations in the new components.
- Lists are virtualized (LazyColumn); thumbnails decode only for visible
  rows, off the main thread, at 192×108.
- Stats/timer updates ride the existing 1s stats tick; no new timers.
- Press/morph animations use `graphicsLayer`/shape interpolation — no
  layout invalidation.

## 6. Testing performed (CI run 52508030342)

- Host suites (C++ 23/23, static validators 13/13) — pass.
- All Gradle unit tests (`:performance`, `:root-extension`,
  `:recorder-core`, `:app`) — pass.
- `:app:assembleDebug` — pass; APK artifact uploaded (10,797,206 bytes).

## 7. Known limitations / not measured here

- **Before/after screenshots**: none captured. This environment has no
  Android device or emulator, and fabricating "screenshots" from mockups
  would misrepresent the app. Capture on device (Dashboard, Settings,
  Recordings, overlay expanded/collapsed) to complete the visual record.
- **Frame-time / memory measurements**: none taken on hardware (no device
  available); §5 lists guarantees that hold by construction. Measure with
  GPU rendering profile / frame metrics on the POCO X3 Pro before/after.
- **UI/instrumented tests**: none exist in the project (Robolectric not
  configured); verification is compile + unit suites + on-device manual
  checks (user). RTL layout uses start/end padding throughout; the
  PlayArrow glyph does not auto-mirror in RTL (minor).
- **Audio level meter**: deferred (would touch the audio thread; not
  required for the overhaul).
- **Strict-player MP4 playback** (Xiaomi Gallery/MT Manager): previously
  reported issue parked by user decision; recordings play in Google Photos.
  If editors/platforms reject files, send a sample MP4 for box-level
  diagnosis (see TEST_REPORT.md).
- Multi-touch/radial menus/drag-and-drop: intentionally not added — no
  functional use in a recorder control surface, and each would add
  gesture-processing cost on the control path.

## V2 polish pass (modern refresh)

- Signature cyan->violet->pink gradient (`KimiaSignatureBrush`) on the
  wordmark, section accents, stat-card bars and recent-recording badges.
- Static ambient glow + dot-grid backdrop (`KimiaGlowBackground`, one
  Canvas draw, no animation) behind all screens.
- Floating glass tab bar (28dp pill, gradient hairline border) with cyan
  selection tokens.
- Profile quick-select redesigned as editorial mini-cards (index
  numerals, gradient selection bar) replacing stock filter chips.
- Record button gains a soft remembered radial halo; timer grows to
  52sp ExtraBold and turns recording-red while recording.
- Display typography: ExtraBold headlines with -0.4sp tracking.
  All additions respect the same rules as V1: no backdrop blur, no
  continuous animation while recording, reduced-motion safe.
