const fs = require('fs');

function edit(p, pairs) {
    let s = fs.readFileSync(p, 'utf8');
    for (const [a, b] of pairs) {
        if (!s.includes(a)) console.log('MISS in', p, ':', a.slice(0, 60));
        s = s.split(a).join(b);
    }
    fs.writeFileSync(p, s);
}

// EntityUtility
edit('src/main/java/thunder/hack/market/util/EntityUtility.java', [
    ['mc.player.getPos()', 'mc.player.getEntityPos()'],
    ['entity.getWorld()', 'entity.getEntityWorld()'],
    ['ent.getScoreboard()', 'mc.world.getScoreboard()'],
    ['mc.player.input.movementForward', 'mc.player.input.movementVector.y'],
    ['mc.player.input.movementSideways', 'mc.player.input.movementVector.x'],
]);

// ItemStackExtractor profil
edit('src/main/java/thunder/hack/market/util/ItemStackExtractor.java', [
    ['profile.gameProfile()', 'profile.getGameProfile()'],
]);

// ScoreboardUtility
edit('src/main/java/thunder/hack/market/util/ScoreboardUtility.java', [
    ['return TextUtility.formatMoney(bal) + "$";',
        'return String.format(java.util.Locale.US, "%,.0f", bal).replace(\',\', \' \') + "$";'],
]);

// ScreenshotHelper: brak beginRead/endRead w 1.21.11
edit('src/main/java/thunder/hack/market/util/ScreenshotHelper.java', [
    ['                fb.beginRead();\n                try { image.loadFromTextureImage(0, false); }\n                finally { fb.endRead(); }',
        '                image.loadFromTextureImage(0, false);'],
]);

// ClickSlot: sygnatura z ItemStackHash
edit('src/main/java/thunder/hack/features/modules/misc/automarket/AutoMarketController.java', [
    ['net.minecraft.item.ItemStack.EMPTY));', 'net.minecraft.screen.sync.ItemStackHash.EMPTY));'],
]);
console.log('done');
