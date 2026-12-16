<script setup lang="ts">
const steps = [
  {
    title: '按局生成并记录承诺',
    text: '每局开始发牌时服务器用密码学安全随机源生成 32 字节 serverSeed，并记录 commit = SHA-256(serverSeed)。'
  },
  {
    title: '派生牌堆种子',
    text: '同时用 HMAC-SHA256(serverSeed, tableId + ":" + roundNo) 派生该局牌堆种子，不同局之间无法互相推算。'
  },
  {
    title: '确定性洗牌（双模式）',
    text: '用牌堆种子驱动 SHA-256 计数器模式并做拒绝采样的随机源，杜绝取模偏差。经典模式（CLASSIC）执行标准 Fisher-Yates 洗牌；不洗牌模式（NO_SHUFFLE）执行聚簇切块洗牌（按点数聚簇并打乱同点花色 → 4~6 张切块洗牌 → 环形随机切牌 → 10 次轻度交换），牌型更集中、节奏更爽快，同样完全由 deckSeed 确定性驱动。'
  },
  {
    title: '发牌',
    text: '洗好后按顺序发出：三家各 17 张，最后 3 张为底牌。底牌在叫地主结束前不会下发给任何玩家。'
  },
  {
    title: '全量留痕与复盘验牌',
    text: 'serverSeed、gameMode 与置换记录 swaps 会完整落库，在结算弹窗「一键验牌」或后台复盘工具中可按对应模式算法重算整桌牌面并核对 commit。'
  }
]

const neverHappens = [
  '让某个人必赢——发牌优化只设定期望胜率区间与概率，受出牌策略与底牌随机性约束',
  '修改整副牌构成——有几个炸弹、几张王在洗牌时即已确定',
  '暗中改牌——任何置换都会完整写入置换日志并可在复盘与验牌中核对'
]
</script>

<template>
  <article class="rules">
    <header class="rules-head">
      <p class="eyebrow">PROVABLY FAIR PROTOCOL</p>
      <h1>发牌规则与验证</h1>
      <p class="lead">每一局牌都是可复现、可自行验证的。下面说明它是怎么产生的。</p>
    </header>

    <section class="rules-sec">
      <h2>一、一局牌是怎么产生的</h2>
      <ol class="steps">
        <li v-for="(step, index) in steps" :key="step.title">
          <span class="index tabular">{{ index + 1 }}</span>
          <div>
            <h3>{{ step.title }}</h3>
            <p>{{ step.text }}</p>
          </div>
        </li>
      </ol>
    </section>

    <section class="rules-sec">
      <h2>二、如何自己验证</h2>
      <p>
        对局落库的 <code>tableId</code>、<code>roundNo</code>、<code>gameMode</code>、<code>serverSeed</code>、
        <code>commit</code> 与 <code>swaps</code> 可按下面步骤完整复现整局初始牌面：
      </p>
      <pre class="code mono"><code>// 1. 校验承诺未被篡改
sha256(serverSeed) === commit

// 2. 派生牌堆种子
deckSeed = HMAC-SHA256(serverSeed, `${tableId}:${roundNo}`)
//    随机数 = SHA-256(deckSeed || counter) 按大端切 31 位，拒绝采样

// 3. 按玩法模式确定性洗牌
//    - CLASSIC（经典模式）：标准 54 张牌执行 Fisher-Yates 洗牌
//    - NO_SHUFFLE（不洗牌模式 · 聚簇切块洗牌）：
//      (a) 按点数 3..2 聚簇并分别打乱同点 4 张花色，大小王 JB/JR 组内打乱拼尾
//      (b) 从头切为 4~6 张牌块（剩余 > 6 时用 4 + rng.nextInt(3) 决定块长）
//      (c) 对牌块列表做 Fisher-Yates 洗牌后展平为 54 张
//      (d) 环形随机切牌：cut = rng.nextInt(54)，从 cut 偏移循环拼接
//      (e) 10 次轻度交换：循环 10 次交换 rng.nextInt(54) 与 rng.nextInt(54)

// 4. 按顺序取 17/17/17/3 张
// 5. 若该局有置换，按 swaps 逐条交换</code></pre>
      <p class="note">
        斗地主牌桌与各娱乐场馆页面已内置本地 SHA-256 验算面板，每局结算后点击「一键验牌」或「本地 SHA-256 验算」即可自动识别经典模式或不洗牌模式并完成核对。
      </p>
    </section>

    <section class="rules-sec">
      <h2>三、发牌体验优化说明</h2>
      <p>
        平台可通过发牌策略对新手前 N 局或指定场景做体验优化：在不改变整副牌构成的前提下，
        按设定的触发概率交换少量牌，使目标座位的期望胜率落在设定区间。
      </p>
      <ul class="bullet-list">
        <li><strong>只换牌，不换牌堆。</strong>这局有几个炸弹、几张王与纯随机完全一致，改变的只是谁拿到。</li>
        <li><strong>置换完整留痕。</strong>所有换牌均记入 <code>swaps</code>（如「座位 0 的 C3 ⇄ 底牌的 JR」）供后台复盘与玩家验牌核对。</li>
        <li><strong>频控与总开关保护。</strong>每条策略均受冷却窗口与单玩家每日配额约束，并有全局开关可一键切回纯随机发牌。</li>
      </ul>
    </section>

    <section class="rules-sec">
      <h2>四、不会发生的事</h2>
      <ul class="never-list">
        <li v-for="item in neverHappens" :key="item">{{ item }}</li>
      </ul>
    </section>

    <section class="rules-sec">
      <h2>五、关于蛙币</h2>
      <p>
        蛙币是拾光牌桌全站通用的虚拟积分：新用户注册赠送初始蛙币，也可通过合作方充值页补充蛙币。
        真人牌桌与娱乐场馆共用同一钱包余额，人机练习不消耗蛙币；蛙币仅用于站内对局娱乐与排行榜展示，不支持提现或兑换实物。
      </p>
    </section>
  </article>
</template>

<style scoped>
.rules {
  max-width: 780px;
  margin: 0 auto;
  padding: 32px 0 64px;
  line-height: 1.75;
  animation: wz-fade-up 220ms var(--ease-snappy);
}

.rules-head {
  margin-bottom: 28px;
}

.eyebrow {
  margin: 0 0 8px;
  color: var(--accent-gold);
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.16em;
}

h1 {
  margin: 0 0 8px;
  font-size: clamp(28px, 4.4vw, 38px);
  font-weight: 700;
  letter-spacing: -0.03em;
  color: var(--text-primary);
}

.lead {
  margin: 0;
  color: var(--text-secondary);
  font-size: 14px;
}

.rules-sec {
  margin-top: 32px;
}

h2 {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 17px;
  font-weight: 700;
  margin: 0 0 14px;
  padding-bottom: 10px;
  border-bottom: 1px solid var(--border-subtle);
  color: var(--text-primary);
}

h2::before {
  content: '';
  width: 6px;
  height: 16px;
  border-radius: 3px;
  background: linear-gradient(180deg, var(--accent-gold-hi), var(--accent-gold-deep));
}

h3 {
  font-size: 14px;
  font-weight: 700;
  margin: 0 0 4px;
  color: var(--text-primary);
}

p {
  margin: 0 0 10px;
  color: var(--text-secondary);
  font-size: 13.5px;
}

.steps {
  list-style: none;
  padding: 0;
  margin: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.steps li {
  display: flex;
  gap: 14px;
  padding: 14px 16px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--bg-surface);
}

.index {
  flex: none;
  width: 26px;
  height: 26px;
  border-radius: 8px;
  background: linear-gradient(135deg, var(--accent-gold-hi), var(--accent-gold));
  color: var(--text-ink);
  display: grid;
  place-items: center;
  font-size: 12.5px;
  font-weight: 800;
  margin-top: 2px;
}

.steps p {
  margin: 0;
  font-size: 13px;
}

.bullet-list,
.never-list {
  margin: 0;
  padding: 0;
  list-style: none;
  color: var(--text-secondary);
  font-size: 13.5px;
}

.bullet-list li,
.never-list li {
  position: relative;
  margin: 8px 0;
  padding-left: 20px;
}

.bullet-list li::before {
  content: '';
  position: absolute;
  left: 4px;
  top: 10px;
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: var(--accent-gold);
}

.never-list li::before {
  content: '✕';
  position: absolute;
  left: 2px;
  top: 0;
  color: var(--accent-loss);
  font-size: 12px;
  font-weight: 700;
}

.bullet-list strong {
  color: var(--text-primary);
}

code {
  padding: 1px 6px;
  border-radius: 5px;
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  color: var(--accent-win);
  font-size: 12px;
}

.code {
  margin: 12px 0;
  padding: 16px 18px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-win);
  background: var(--bg-inset);
  overflow-x: auto;
  font-size: 12.5px;
  line-height: 1.7;
  color: var(--text-primary);
}

.code code {
  padding: 0;
  border: 0;
  background: transparent;
  color: inherit;
}

.note {
  color: var(--text-muted);
  font-size: 12.5px;
}
</style>
