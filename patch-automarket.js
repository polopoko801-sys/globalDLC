const fs = require('fs');
const p = 'src/main/java/thunder/hack/features/modules/misc/AutoMarket.java';
let s = fs.readFileSync(p, 'utf8');

const header = `public class AutoMarket extends Module implements SettingsContainer {
    public AutoMarket() {
        super("Auto-Market", Category.MISC);
    }

    private final List<Setting> marketSettings = new ArrayList<>();

    @Override
    public List<Setting> getMarketSettingsList() {
        return marketSettings;
    }

    /** Ustawienia pokazywane na stronie AutoMarket, w kolejności z BK. */
    public List<Setting> getDisplaySettings() {
        return marketSettings.stream()
                .filter(s -> s != aggressiveMode && s != rapyMode && s != minestarMode)
                .toList();
    }

`;
s = s.replace('public class AutoMarket extends Module {\n', header);

// Drop duplicated declaration + getDisplaySettings + addAll list that lived mid-file.
const dupStart = s.indexOf('    private final List<Setting> marketSettings = new ArrayList<>();\n\n    /** Ustawienia pokazywane na stronie AutoMarket, w kolejności z BK. */');
if (dupStart > 0) {
    const dupEndAnchor = '    {\n        marketSettings.addAll(List.of(';
    const dupEnd = s.indexOf(dupEndAnchor, dupStart);
    if (dupEnd > 0) {
        s = s.slice(0, dupStart) + '    {\n' + s.slice(dupEnd + dupEndAnchor.length);
    }
}

// remove leftover argument list of the initializer block
const listStart = s.indexOf('    {\n');
const argList = `                configName,
                openBind, quickAddBind, scanKey,
                autoJump, autoRepair, discordWebhookUrl, webhookScreenshot,
                cheapColor, expensiveColor,
                aggressiveMode, rapyMode, minestarMode,
                toggleMarket, openConfig));

`;
s = s.replace(argList, '');

fs.writeFileSync(p, s);
console.log('ok');
