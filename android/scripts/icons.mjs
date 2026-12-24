// Writes the desktop app's SVG icons as Android vector drawables. Run it from anywhere after adding
// a name below: node android/scripts/icons.mjs
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const root = fileURLToPath(new URL('../../', import.meta.url));
const out = `${root}android/app/src/main/res/drawable/`;
const icons = {
  common: `deezer jellyfin plex soundcloud spotify subsonic tidal youtubemusic explicit`,
  lucide: `arrow-up-down check chevron-down chevron-left chevron-right circle-alert circle-check
    clock disc-3 download ellipsis folder heart heart-filled house library-big
    link list-end list-music list-plus list-start log-out mic-vocal music pause-filled play-filled plus
    radio repeat repeat-one search settings shuffle skip-back skip-forward
    trash-2 user-round x`,
};

const attributes = text => Object.fromEntries([...text.matchAll(/([\w-]+)="([^"]*)"/g)].map(([, k, v]) => [k, v]));
const n = value => Number(value ?? 0);

// Every shape as the path data Android draws.
const shapes = {
  path: a => a.d,
  line: a => `M${n(a.x1)},${n(a.y1)}L${n(a.x2)},${n(a.y2)}`,
  polyline: a => `M${a.points.trim()}`,
  polygon: a => `M${a.points.trim()}Z`,
  circle: a => ellipse(n(a.cx), n(a.cy), n(a.r), n(a.r)),
  ellipse: a => ellipse(n(a.cx), n(a.cy), n(a.rx), n(a.ry)),
  rect: a => {
    const [x, y, w, h] = [n(a.x), n(a.y), n(a.width), n(a.height)];
    const r = Math.min(n(a.rx ?? a.ry), w / 2, h / 2);
    const arc = (dx, dy) => (r ? `a${r},${r} 0 0 1 ${dx},${dy}` : '');
    return `M${x + r},${y}h${w - 2 * r}${arc(r, r)}v${h - 2 * r}${arc(-r, r)}h${2 * r - w}${arc(-r, -r)}v${2 * r - h}${arc(r, -r)}z`;
  },
};
const ellipse = (x, y, rx, ry) => `M${x - rx},${y}a${rx},${ry} 0 1 0 ${2 * rx},0a${rx},${ry} 0 1 0 ${-2 * rx},0z`;

mkdirSync(out, { recursive: true });
for (const [pack, names] of Object.entries(icons)) {
  for (const name of names.trim().split(/\s+/)) {
    const svg = readFileSync(`${root}assets/icons/${pack}/${name}.svg`, 'utf8').replace(/<!--[\s\S]*?-->/g, '');
    if (/<(g|use|mask|defs)\b|transform="(?!translate\()/.test(svg)) throw new Error(`${name} uses SVG this script cannot read`);
    const outer = attributes(svg.match(/<svg([^>]*)>/)[1]);
    const [, , width, height] = (outer.viewBox ?? `0 0 ${outer.width} ${outer.height}`).split(/[\s,]+/).map(Number);
    // A logo drawn in several colours keeps them. Everything else is white, for the app to tint.
    const colourful = new Set([...svg.matchAll(/fill="(#[^"]+)"/g)].map(([, colour]) => colour)).size > 1;
    const paths = [...svg.matchAll(/<(path|line|polyline|polygon|circle|ellipse|rect)\b([^>]*?)\/?>/g)].map(([, tag, text]) => {
      const a = { ...outer, ...attributes(text), width: attributes(text).width, height: attributes(text).height };
      const lines = [`android:pathData="${shapes[tag](a)}"`];
      if (a.fill !== 'none') lines.push(`android:fillColor="${colourful ? a.fill : '#FFFFFFFF'}"`);
      if (a['fill-rule'] === 'evenodd') lines.push('android:fillType="evenOdd"');
      if (a.stroke && a.stroke !== 'none') {
        lines.push('android:strokeColor="#FFFFFFFF"', `android:strokeWidth="${a['stroke-width'] ?? 1}"`);
        if (a['stroke-linecap']) lines.push(`android:strokeLineCap="${a['stroke-linecap']}"`);
        if (a['stroke-linejoin']) lines.push(`android:strokeLineJoin="${a['stroke-linejoin']}"`);
      }
      const path = `    <path\n        ${lines.join('\n        ')} />`;
      const moved = a.transform?.match(/^translate\(([-\d.]+)[\s,]+([-\d.]+)\)$/);
      return moved
        ? `    <group android:translateX="${moved[1]}" android:translateY="${moved[2]}">\n${path}\n    </group>`
        : path;
    });
    if (!paths.length) throw new Error(`${name} has nothing to draw`);
    writeFileSync(
      `${out}ic_${name.replaceAll('-', '_')}.xml`,
      `<!-- Written by android/scripts/icons.mjs from assets/icons/${pack}/${name}.svg. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="${+(24 * height / width).toFixed(2)}dp"
    android:viewportWidth="${width}"
    android:viewportHeight="${height}">
${paths.join('\n')}
</vector>
`,
    );
  }
}
