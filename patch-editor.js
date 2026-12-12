const fs = require('fs');

let p = 'src/main/java/thunder/hack/features/modules/render/Lyrics3D.java';
let s = fs.readFileSync(p, 'utf8');
s = s.replace(
  '    private void replay() {',
  '    public thunder.hack.lyrics3d.utility.render.lyrics.LyricsOptions getLyricsOptions() { return options; }\n\n    private void replay() {'
);
fs.writeFileSync(p, s);

p = 'src/main/java/thunder/hack/gui/lyrics/LyricsEditorScreen.java';
s = fs.readFileSync(p, 'utf8');

const oldMatrix = [
  '            org.joml.Matrix4f matrix = new org.joml.Matrix4f(context.getMatrices().peek().getPositionMatrix())',
  '                    .translate(RIGHT + VIEW_W / 2, top + h * 0.59f, 100)',
  '                    .rotateX(pitch).rotateY(yaw).scale(fit);'
].join('\n');

const newMatrix = [
  '            org.joml.Matrix3x2f pose = thunder.hack.utility.render.GuiRender.pose(context);',
  '            org.joml.Matrix4f base = new org.joml.Matrix4f(',
  '                    pose.m00, pose.m01, 0, 0,',
  '                    pose.m10, pose.m11, 0, 0,',
  '                    pose.m20, pose.m21, 1, 0,',
  '                    0, 0, 0, 1);',
  '            org.joml.Matrix4f matrix = base.translate(RIGHT + VIEW_W / 2, top + h * 0.59f, 100)',
  '                    .rotateX(pitch).rotateY(yaw).scale(fit);'
].join('\n');

if (!s.includes(oldMatrix)) { console.error('matrix snippet not found'); process.exit(1); }
s = s.replace(oldMatrix, newMatrix);

s = s.replace(
  'c.setColor(new thunder.hack.lyrics3d.utility.colors.ColorRGBA(Color.HSBtoRGB(hue, 0.7f, 1f)));',
  'int rgb = Color.HSBtoRGB(hue, 0.7f, 1f);\n                        c.setColor(new thunder.hack.lyrics3d.utility.colors.ColorRGBA((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255));'
);
fs.writeFileSync(p, s);
console.log('ok');
