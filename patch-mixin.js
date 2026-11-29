const fs = require('fs');
const p = 'src/main/java/thunder/hack/injection/MixinHandledScreen.java';
let s = fs.readFileSync(p, 'utf8');

s = s.replace('    private Runnable postRender;',
`    private Runnable postRender;

    /** AutoMarket: skan ofert + podświetlenia w każdym oknie kontenera. */
    @Unique
    private final thunder.hack.features.modules.misc.automarket.HandledScreenLogic autoMarketLogic =
            new thunder.hack.features.modules.misc.automarket.HandledScreenLogic();`);

s = s.replace(`    @Inject(method = "render", at = @At("TAIL"))
    private void onRender(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (Module.fullNullCheck()) return;`,
`    @Inject(method = "render", at = @At("TAIL"))
    private void onRender(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (Module.fullNullCheck()) return;
        autoMarketLogic.render(context, getTitle(), x, y);`);

s = s.replace(`        if (Module.fullNullCheck()) return;
        double mouseX = click.x();
        double mouseY = click.y();
        int button = click.button();
`,
`        if (Module.fullNullCheck()) return;
        double mouseX = click.x();
        double mouseY = click.y();
        int button = click.button();

        // AutoMarket: Ctrl + klik wypisuje, czemu oferta pasuje (lub nie) do listy.
        if (autoMarketLogic.consumeClick(slot -> isPointOverSlot(slot, mouseX, mouseY))) {
            cir.setReturnValue(true);
            return;
        }
`);

fs.writeFileSync(p, s);
console.log('ok');
