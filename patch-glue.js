const fs = require('fs');

// 1) AutoMarketHistoryManager: publiczny listener pakietów + brak zależności od BK event busa
{
    const p = 'src/main/java/thunder/hack/features/modules/misc/AutoMarketHistoryManager.java';
    let s = fs.readFileSync(p, 'utf8');
    s = s.replace('        MarketClient.getInstance().getEventManager().subscribe(this);\n', '');
    s = s.replace('    public List<HistoryEntry> getHistory() {',
        '    public EventListener<ReceivePacketEvent> getOnReceivePacket() {\n        return onReceivePacket;\n    }\n\n    public List<HistoryEntry> getHistory() {');
    fs.writeFileSync(p, s);
}

// 2) MarketClient: event manager shim (subskrypcje obsługuje moduł)
{
    const p = 'src/main/java/thunder/hack/market/MarketClient.java';
    let s = fs.readFileSync(p, 'utf8');
    s = s.replace('    public AutoMarket autoMarket() {',
        '    /** Zdarzenia BK rozsyła nasz moduł; ten obiekt tylko przyjmuje subskrypcje. */\n' +
        '    public EventManager getEventManager() {\n        return EventManager.INSTANCE;\n    }\n\n    public AutoMarket autoMarket() {');
    s = s.replace('    public static final class ModuleLookup {',
        '    public static final class EventManager {\n' +
        '        private static final EventManager INSTANCE = new EventManager();\n\n' +
        '        public void subscribe(Object listener) {\n        }\n\n' +
        '        public void unsubscribe(Object listener) {\n        }\n    }\n\n' +
        '    public static final class ModuleLookup {');
    fs.writeFileSync(p, s);
}

// 3) AutoMarket: saveActiveProfile
{
    const p = 'src/main/java/thunder/hack/features/modules/misc/AutoMarket.java';
    let s = fs.readFileSync(p, 'utf8');
    s = s.replace('    public AutoMarketConfigManager getConfigManager() {',
        '    /** Zapis aktywnego profilu - wołane przez fasadowy config manager. */\n' +
        '    public void saveActiveProfile() {\n' +
        '        if (!loading && !loadingProfile) configManager.save(activeProfile);\n' +
        '    }\n\n' +
        '    public AutoMarketConfigManager getConfigManager() {');
    // dispatch pakietów również do menadżera historii
    s = s.replace('    public void onPacketEvent(PacketEvent.Receive event) {\n        onPacket.onEvent(new ReceivePacketEvent(event.getPacket()));\n    }',
        '    public void onPacketEvent(PacketEvent.Receive event) {\n' +
        '        ReceivePacketEvent marketEvent = new ReceivePacketEvent(event.getPacket());\n' +
        '        onPacket.onEvent(marketEvent);\n' +
        '        AutoMarketHistoryManager history = AutoMarketHistoryManager.getInstance();\n' +
        '        if (history != null) history.getOnReceivePacket().onEvent(marketEvent);\n    }');
    fs.writeFileSync(p, s);
}

// 4) ScreenHandlerAccessor: slots
{
    const p = 'src/main/java/thunder/hack/market/util/ScreenHandlerAccessor.java';
    let s = fs.readFileSync(p, 'utf8');
    s = s.replace('import net.minecraft.screen.ScreenHandler;',
        'import net.minecraft.screen.ScreenHandler;\nimport net.minecraft.screen.slot.Slot;\nimport net.minecraft.util.collection.DefaultedList;');
    s = s.replace('    @Accessor("revision")\n    int getRevision();',
        '    @Accessor("revision")\n    int getRevision();\n\n    @Accessor("slots")\n    DefaultedList<Slot> getSlots();');
    fs.writeFileSync(p, s);
}

// 5) ClickSlot modifiedStacks generic
{
    const p = 'src/main/java/thunder/hack/features/modules/misc/automarket/AutoMarketController.java';
    let s = fs.readFileSync(p, 'utf8');
    s = s.replace('new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<net.minecraft.item.ItemStack>(),',
        'new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<>(),');
    fs.writeFileSync(p, s);
}
console.log('ok');
