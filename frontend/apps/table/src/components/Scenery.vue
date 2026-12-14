<script setup lang="ts">
import { scene } from '../ambience'
</script>
<template>
  <div class="scenery" :data-scene="scene" aria-hidden="true" :key="scene">
    <div class="vista"></div>
    <div class="water"></div>
    <div v-if="scene === 2" class="firework"></div>
    <i v-for="n in 14" :key="n" :style="{left: (n * 37 % 100) + '%', animationDelay: -n * 1.31 + 's', animationDuration: (8 + n % 6) + 's'}"></i>
    <span v-if="scene === 0 || scene === 2" class="lantern"></span>
    <div class="felt"></div>
  </div>
</template>
<style scoped>
.scenery { isolation:isolate; position:absolute; inset:0; pointer-events:none; overflow:hidden; background:#062d2a; --petal:#ff9282; }
.vista { position:absolute; inset:0; background:url('../assets/lantern-lake.webp') center top / 100% auto no-repeat; }
.scenery:not([data-scene="0"]) .vista {
  height:min(100%, 50vw);
  background: url('../assets/seasons.webp') var(--pos) / 200% 200%;
  transform:scale(1.02);
}
[data-scene="1"] { --pos:0 0; --petal:#cce775; background:#0b3926; }
[data-scene="2"] { --pos:100% 0; --petal:#ffce60; background:#261922; }
[data-scene="3"] { --pos:0 100%; --petal:white; background:#14243c; }
[data-scene="4"] { --pos:100% 100%; --petal:#ffc0d4; background:#422337; }
.scenery::before { content:''; position:absolute; inset:0; z-index:1; background:linear-gradient(#04181917, #04181940 18vw,transparent min(45vw,95%)); }
.vista { mask-image:linear-gradient(#000 10%,#000 min(28vw,68%),transparent min(46vw,100%)); }
.felt { position:absolute; inset:0; background:repeating-linear-gradient(42deg,#ffffff08 0 1px,transparent 1px 3px),radial-gradient(ellipse at bottom,#19615b66,transparent 80%); mask-image:linear-gradient(transparent 40%,black); }
.water { position:absolute; inset:41% 5% 0; background:repeating-radial-gradient(ellipse 130px 6px at center,#ffc67129 0 1px,transparent 3px 26px); mask-image:linear-gradient(transparent,#0008,transparent); animation:tide 6s ease-in-out infinite alternate; }
@keyframes tide { to { transform:scale(1.25,1.14); opacity:.2 } }
i { position:absolute; top:-16px; width:6px; height:11px; background:var(--petal); border-radius:90% 0; animation:fall linear infinite; opacity:.68; }
[data-scene="3"] i { border-radius:50%; width:4px; height:4px; }
@keyframes fall { 50% { transform:translate(-40px,50vh) rotate(210deg) } to { transform:translate(30px,100vh) rotate(480deg) } }
.lantern { position:absolute; left:13%; top:-12px; width:clamp(24px,3vw,46px); height:14%; border-bottom:6px solid #bf7a26; transform-origin:top; animation:sway 3s ease-in-out infinite alternate; background:linear-gradient(#dfba62,#ac6636) center / 1px 100% no-repeat; }
.lantern::after { content:''; position:absolute; top:100%; width:100%; aspect-ratio:.86; border-radius:45%; background:repeating-linear-gradient(90deg,#7d180d55 0 1px,transparent 1px 16%),radial-gradient(#ffd569,#dd3721 57%,#79160c); box-shadow:0 3px #cf8b34,0 0 30px #fa641682; }
@keyframes sway { from {transform:rotate(-7deg)} to {transform:rotate(9deg)} }
.firework { position:absolute; top:15%; right:27%; width:110px; aspect-ratio:1; border-radius:50%; background:repeating-conic-gradient(#ffe687 0 1deg,transparent 2deg 14deg); mask-image:radial-gradient(transparent 32%,black 58%,transparent 70%); animation:burst 4s infinite; }
@media (max-width:600px) and (orientation:portrait) {
  .scenery .vista, .scenery:not([data-scene="0"]) .vista {
    height: 56%;
    width: 180%;
    left: -40%;
    mask-image: linear-gradient(black 36%, transparent);
  }
  .scenery[data-scene="0"] .vista { background-size:100% 100%; }
  .lantern { left: 23%; height: 7%; }
}
@keyframes burst { 0%,60% {transform:scale(0)} 78% {opacity:1} 100% {transform:scale(1.4);opacity:0} }
</style>