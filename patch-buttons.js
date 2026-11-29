const fs = require('fs');

// --- ESP: add openEditor setting + EventSetting handler ---
let p = 'src/main/java/thunder/hack/features/modules/render/ESP.java';
let s = fs.readFileSync(p, 'utf8');

s = s.replace(
  '    private final Setting<Boolean> players = new Setting<>("Players", true);',
  [
    '    /** Klamka "Open Editor" jak w BK - kliknięcie w ClickGUI otwiera okno edytora ESP. */',
    '    private final Setting<Boolean> openEditor = new Setting<>("OpenEditor", false);',
    '',
    '    @meteordevelopment.orbit.EventHandler',
    '    public void onSettingChange(thunder.hack.events.impl.EventSetting e) {',
    '        if (e.getSetting() == openEditor && openEditor.getValue()) {',
    '            openEditor.setValueSilent(false);',
    '            mc.execute(() -> thunder.hack.gui.esp.EspEditorScreen.open(this));',
    '        }',
    '    }',
    '',
    '    private final Setting<Boolean> players = new Setting<>("Players", true);'
  ].join('\n')
);
fs.writeFileSync(p, s);

// --- Lyrics3D: same ---
p = 'src/main/java/thunder/hack/features/modules/render/Lyrics3D.java';
s = fs.readFileSync(p, 'utf8');

s = s.replace(
  '    private final Setting<Boolean> comets = new Setting<>("Comets", false);',
  [
    '    private final Setting<Boolean> comets = new Setting<>("Comets", false);',
    '',
    '    /** Klamka "Open Editor" jak w BK - kliknięcie w ClickGUI otwiera okno edytora Lyrics 3D. */',
    '    private final Setting<Boolean> openEditor = new Setting<>("OpenEditor", false);',
    '',
    '    @meteordevelopment.orbit.EventHandler',
    '    public void onSettingChange(thunder.hack.events.impl.EventSetting e) {',
    '        if (e.getSetting() == openEditor && openEditor.getValue()) {',
    '            openEditor.setValueSilent(false);',
    '            mc.execute(() -> thunder.hack.gui.lyrics.LyricsEditorScreen.open(this));',
    '        }',
    '    }'
  ].join('\n')
);
fs.writeFileSync(p, s);

console.log('ok');
