const fs = require('fs');
const p = 'src/main/java/thunder/hack/market/util/ClientConstants.java';
const lines = fs.readFileSync(p, 'utf8').split('\n');
let lastComment = null;
const out = lines.map(line => {
    const t = line.trim();
    if (t.startsWith('//')) {
        lastComment = t.replace(/^\/\/\s?/, '');
        return line;
    }
    if (line.includes('XS.d(') && lastComment !== null) {
        const text = lastComment;
        return line.replace(/XS\.d\("[0-9a-fA-F]*"\)/, JSON.stringify(text).replace(/^"|"$/g, '"'));
    }
    return line;
});
let s = out.join('\n');
s = s.replace(/XS\.d\("[0-9a-fA-F]*"\)/g, '""');
fs.writeFileSync(p, s);
console.log('done');
