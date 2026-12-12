const fs = require('fs');
const p = 'src/main/java/thunder/hack/features/modules/misc/automarket/AutoMarketController.java';
let s = fs.readFileSync(p, 'utf8');
s = s.replace(`                SCHEDULER.schedule(() -> mc.execute(() -> {
                    byte[] shot = _screenshot ? ScreenshotHelper.takeScreenshotBytes() : null;
                    DiscordWebhook.sendPurchaseNotificationWithScreenshot(
                            _webhookUrl, _itemName, _price, _server, _amount, _enchants, _lore, shot);
                }), 1500, TimeUnit.MILLISECONDS);`,
`                SCHEDULER.schedule(() -> mc.execute(() -> {
                    if (!_screenshot) {
                        DiscordWebhook.sendPurchaseNotificationWithScreenshot(
                                _webhookUrl, _itemName, _price, _server, _amount, _enchants, _lore, null);
                        return;
                    }
                    ScreenshotHelper.takeScreenshotBytes(shot -> DiscordWebhook.sendPurchaseNotificationWithScreenshot(
                            _webhookUrl, _itemName, _price, _server, _amount, _enchants, _lore, shot));
                }), 1500, TimeUnit.MILLISECONDS);`);
fs.writeFileSync(p, s);
console.log('ok');
