# EdgeVisionLab UI Design System

> **Brand**: EdgeVisionLab  
> **Subtitle**: On-device Face Intelligence & OS-aware Inference  
> **Visual Direction**: Restrained Dark Technical Console (AI developer instrumentation & OS telemetry)

---

## 1. Color Tokens (`EdgeVisionColors`)

All surfaces use flat graphite tones separated by crisp `1.dp` structural hairlines (`border`) rather than heavy drop shadows, neon glows, or large gradients.

| Token | Hex | Role |
|---|---|---|
| `canvas` | `#0B0F14` | Primary dark graphite viewport background |
| `surface` | `#121820` | Primary console panel surface |
| `surfaceElevated` | `#18202B` | Bottom navigation bar & elevated inspector panels |
| `surfaceRecessed` | `#0E131A` | Recessed metric wells, inputs, chart tracks |
| `surfaceOverlay` | `#D90B0F14` | Translucent camera HUD strips |
| `border` | `#232D3B` | `1.dp` panel and row hairlines |
| `borderStrong` | `#334257` | Focused/interactive outlines |
| `gridLine` | `#1A222E` | Subtle chart grid markers |
| `textPrimary` | `#E6EDF5` | Primary labels & headings |
| `textSecondary` | `#93A3B8` | Secondary descriptions & row keys |
| `textMuted` | `#607086` | Units, micro-labels, disabled text |
| `accent` | `#38BDF8` | Primary interactive cyan-blue accent |
| `success` | `#34D399` | Live confirmed, Binder connected, ready states |
| `warning` | `#FBBF24` | Pending confirmation, model missing, awaiting data |
| `danger` | `#F87171` | Presentation attack rejected, timeout, camera/IPC failure |

---

## 2. Typography & Tabular Numerals

- **Prose / Labels**: Sans-serif Material 3 scale (`titleMedium` 15sp SemiBold, `titleSmall` 13sp SemiBold, `bodyMedium` 13sp, `bodySmall` 12sp, `labelMedium` 11sp uppercase section headers, `labelSmall` 10sp tracked metadata).
- **Telemetry Numerics (`EdgeVisionMonoTypography`)**: `FontFamily.Monospace` with `fontFeatureSettings = "tnum"` (tabular figures) across all PIDs, latency readouts, percentages, frame counters, and status badges so live updates never jitter horizontally.
  - `metricHero`: 24sp SemiBold
  - `metricLarge`: 18sp SemiBold
  - `metricMedium`: 14sp Medium
  - `metricSmall`: 12sp Medium
  - `micro`: 10sp Medium (+0.6sp tracking)

---

## 3. Spacing & Shape Tokens

- **Spacing (`EdgeVisionSpacing`)**: `xxs=4dp`, `xs=6dp`, `sm=8dp`, `md=12dp`, `lg=16dp`, `xl=20dp`, `xxl=24dp`.
- **Shapes (`ConsoleShapes`)**:
  - Badges & chart bars: `4.dp`
  - Metric wells, buttons, segmented controls, text inputs: `6.dp`
  - Technical panels (`ConsolePanel`): `8.dp`
  - Live camera viewport: `10.dp`

---

## 4. Component Architecture

All screens are **Stateless Composables** receiving immutable state slices from `LabUiState` (`collectAsStateWithLifecycle()`) and dispatching `LabEvent` callbacks back to the single `AppViewModel` hosted in `MainActivity`.

- `ui/theme/EdgeVisionTheme.kt` — Color, spacing, shape, and tabular monospace tokens.
- `ui/components/ConsoleIcons.kt` — Custom `1.6f` stroke geometric `ImageVector` icon set (zero external icon library bloat).
- `ui/components/ConsoleComponents.kt` — `StatusIndicatorDot`, `StatusBadge`, `SectionHeader`, `ConsolePanel`, `MetricCell`, `TelemetryRow`, `StateBanner`, `SegmentedOptionRow`, nanosecond formatting helpers.
- `ui/i18n/AppLanguageStore.kt` — Native Android `values/strings.xml` + `values-zh-rCN/strings.xml` bilingual provider (`ProvideAppLanguage`) with `SharedPreferences` persistence. Defaults to system locale and switches in-place without recreating `Activity`, `AppViewModel`, or `CameraFeed`.
- `ui/components/LabChrome.kt` — Compact `LabTopBar` (with top-right `中/EN` toggle beside backend badge) and accessible `LabBottomNavBar` (`Live`/`实时检测`, `People`/`身份管理`, `System`/`系统监控`, `Benchmark`/`性能实验`).
- `ui/screens/LiveScreen.kt` — Dominant camera viewport with corner reticles, real-time status HUD, explicit permission/error/model-unavailable overlays, Liveness + Identity decision strip, and real 3×2 per-stage latency telemetry (`TOTAL`, `SCRFD`, `PAD`, `EdgeFace`, `Other`, `IPC RTT`) + non-double-counting proportional timing bar (`Other` captures remaining overhead; Remote `IPC RTT` deducts remote `PAD + EdgeFace` so only pure IPC transport overhead is added). Adapts to side-by-side landscape layout on wide viewports.
- `ui/screens/PeopleScreen.kt` — Local identity store status (`STORE UNAVAILABLE` / `STORE READY · EMPTY` / `STORE CONNECTED`, never claiming encryption key verification from an empty store read), PAD-gated enrollment workflow, selectable registered identity list, and deletion controls. No synthetic avatars or fabricated logs.
- `ui/screens/SystemScreen.kt` — Process PIDs (`mainPid`, `workerPid`), `Local` / `Remote (Binder)` segmented switch, Binder IPC connection & RTT telemetry (explicitly separating Disconnected vs Connected-Idle vs Connected-Active), and `FrameScheduler` Semaphore permit gauge (explicitly showing unavailable state when `scheduler == null`). No fabricated CPU/RAM metrics.
- `ui/screens/BenchmarkScreen.kt` — Animated KPI metrics (`FPS`, `Samples`, `P50`, `P95`, `Drop Rate`, `IPC P95`), proportional latency percentile bar chart, scheduler drop-rate integrity bar, and explicit empty state when `summary == null`. Manual capture/export buttons remain disabled until backend lifecycle events exist.

---

## 5. Pending Backend Interfaces (Not Yet Exposed in `AppViewModel`)

The UI intentionally does **not** fabricate or simulate data for capabilities absent from `LabUiState` / `LabEvent`:

1. **Benchmark Capture Lifecycle**: `StartBenchmarkCapture`, `StopBenchmarkCapture`, and `ExportBenchmarkCsv` events + recording state / export result fields in `BenchmarkState` (currently `Record session` and `Export CSV` buttons are rendered disabled).
2. **System CPU / Memory Telemetry**: `SystemState` does not expose CPU utilization or RSS/PSS memory metrics; these will be added only when measured fields are provided by the backend.
3. **Android Studio `@Preview` Annotations**: `app/build.gradle.kts` currently omits `androidx.compose.ui:ui-tooling-preview`. Preview fixtures and entrypoints are ready in `ui/preview/LabPreviewCatalog.kt` and can be annotated with `@Preview` once `debugImplementation("androidx.compose.ui:ui-tooling-preview")` is added.
