# BK Client — render, skopiowane w całości

Tutaj leży **cały render BK Clienta**, skopiowany 1:1 z
`/c/Users/HardPC/Downloads/BKClient-Full-main/BKClient-Full-main` (tylko do czytania):

| katalog | co to jest | pliki |
|---|---|---|
| `java/render/` | `dev.bkclient.utility.render` — `DrawUtility` (ich Render2D), `Draw3DUtility` (ich Render3D), `ScissorUtility`, `CustomRenderTarget`, `StreamedTexture`, `RingRenderer`, `CrystalRenderer`, `BKEngineShaderEspRenderer`, `TargetCubesRenderer`, `DashTrailRenderer`, ... | 38 |
| `java/framework/` | `framework.shader` (`GlProgram`, `BlurProgram`, `GlassVaporPost`, `FogBlurPost`, ...), `framework.objects` (`BorderRadius`, gradienty), `framework.msdf` (fonty MSDF), `framework.base` (`CustomDrawContext`) | — |
| `java/utility/colors/` | `ColorRGBA`, `Colors` — ich typy kolorów | 2 |
| `java/utility/math/` | `MathUtility` | 1 |
| `java/utility/interfaces/` | `IMinecraft`, `IWindow` — ich dostęp do `mc` i okna | — |
| `java/render/batching/` | ich batche rysowania (rect, rounded, squircle, ikony, blur, cień) | 13 |
| `java/mixin/render/` | mixiny renderu (dostęp do framebufferów, `RenderPhase`, `LivingEntityRenderer`) | — |
| `java/systems/render-events/` | `Render3DEvent` i spółka — ich eventy renderu | — |
| `java/ui/clicksys-port/render/` | render portu (GUI z BK) | — |
| `java/systems/cosmetics-render/` | render kosmetyków | — |
| `resources/shaders/` | **wszystkie ich shadery** (`.fsh`/`.vsh`/`.glsl`): `gui/`, `vapor/`, `bkengine/` (ESP dual-Kawase), `blur`, `target_esp/`, `world/`, `sky` | 146 |

Razem: **237 plików .java + 146 shaderów, ~2.2 MB.** Nic nie zostało pominięte.

## Dlaczego to nie leży w `src/main/java/thunder/hack/utility/render`

Bo ten kod nie skompiluje się sam i wywaliłby build całego klienta:

* `DrawUtility`/`Draw3DUtility` ciągną `dev.bkclient.BKClientInit`, ich `GlProgram` + programy
  (`SkyShaderProgram`, `AmbientPost`, `TargetLensPost`, ...) i ich batche — czyli pół ich frameworka,
* ich shadery ładują się przez `BKClientInit.id(...)` z ich namespace'u `bkclient`,
* `BKEngineShaderEspRenderer` jest pisany pod **API framebufferów 1.21.4** (`SimpleFramebuffer`,
  `Framebuffer`, ręczne `glBindFramebuffer`), a my jesteśmy na **1.21.11**,
* ich mixiny potrzebują ich `bkclient.mixins.json` i accessorów.

Katalog `bk-render/` jest **poza source setem Gradle** (build.gradle nie ma własnego `sourceSets`),
więc build zostaje zielony — to jest materiał źródłowy, z którego portujemy kawałek po kawałku.

## Co już z tego mamy w kliencie (port zrobiony)

| BK | u nas |
|---|---|
| `framework/shader/impl/GlassVaporPost` + `resources/shaders/vapor/*` | `utility/render/GlassVaporRenderer` + `LiquidGlass` + `glass_vapor.fsh` |
| `RenderUtility` / `ScissorUtility` | `Render2DEngine.addWindow/popWindow`, `drawRound*`, `drawBlurredShadow` |
| `Draw3DUtility` | `Render3DUtil` + `Render3DEngine` |
| `CustomRenderTarget` | `ScreenCapture` |
| `StreamedTexture` | `TextureStorage` |
| `PlayerHeadSkins` | `HeadTextures` |
| `ColorRGBA`/`Colors` | `java.awt.Color` + `ColorPalette` |

## Co jeszcze jest do podłączenia (w tej kolejności warto)

1. **`bkengine/esp_up|esp_down|esp_combine`** + `BKEngineShaderEspRenderer` — ich podwójny Kawase,
   czyli „silnik ESP" z poświatą, wypełnieniem, outline i shimmerem. To jest to, o co chodzi
   w „ESP ma wyglądać jak w BK"; wymaga przepisania framebufferów z 1.21.4 na 1.21.11.
2. **`framework/shader/GlProgram` + `shaders/gui/*`** — ich prostokąty/squircle/rounded-texture
   rysowane shaderem (idealne krawędzie, prawdziwy squircle) zamiast naszych `drawRound`.
3. **`batching/*`** — ich batche, żeby te shadery szły jednym draw callem.
4. **`msdf/`** — ich fonty MSDF (ostre na każdym rozmiarze).

Każdy z tych punktów to osobny, sprawdzalny krok: podmiana jednej rzeczy, kompilacja, test w grze.
