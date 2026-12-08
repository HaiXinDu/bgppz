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
    title: '确定性洗牌',
    text: '用牌堆种子驱动 Fisher-Yates 洗牌，随机数来自 SHA-256 计数器模式并做拒绝采样，杜绝取模偏差。'
  },
  {
    title: '发牌',
    text: '洗好后按顺序发出：三家各 17 张，最后 3 张为底牌。底牌在叫地主结束前不会下发给任何玩家。'
  },
  {
    title: '全量留痕与后台复盘',
    text: 'serverSeed 与置换记录 swaps 会完整落库，在后台复盘工具中可按算法重算整桌牌面并核对 commit。'
  }
]

const neverHappens = [
  '让某个人必赢——发牌优化只设定期望胜率区间与概率，受出牌策略与底牌随机性约束',
  '修改整副牌构成——有几个炸弹、几张王在洗牌时即已确定',
  '暗中改牌——任何置换都会完整写入 deal_swap_log 并可在复盘中核对'
]
</script>

<template>
  <article class="rules">
    <header>
      <h1>发牌规则与验证</h1>
      <p class="lead">每一局牌都是可复现、可自行验证的。下面说明它是怎么产生的。</p>
    </header>

    <section>
      <h2>一、一局牌是怎么产生的</h2>
      <ol class="steps">
        <li v-for="(step, index) in steps" :key="step.title">
          <span class="index">{{ index + 1 }}</span>
          <div>
            <h3>{{ step.title }}</h3>
            <p>{{ step.text }}</p>
          </div>
        </li>
      </ol>
    </section>

    <section>
      <h2>二、如何自己验证</h2>
      <p>
        对局落库的 <code>tableId</code>、<code>roundNo</code>、<code>serverSeed</code>、
        <code>commit</code> 与 <code>swaps</code> 可按下面步骤完整复现整局初始牌面：
      </p>
      <pre class="code"><code>// 1. 校验承诺未被篡改
sha256(serverSeed) === commit

// 2. 派生牌堆种子
deckSeed = HMAC-SHA256(serverSeed, `${tableId}:${roundNo}`)

// 3. 用 deckSeed 做 Fisher-Yates 洗牌
//    随机数 = SHA-256(deckSeed || counter) 按大端切 32 位，拒绝采样
// 4. 按顺序取 17/17/17/3 张
// 5. 若该局有置换，按 swaps 逐条交换</code></pre>
      <p class="note">
        完整可运行的校验代码见项目内的 <code>docs/发牌规则与验证说明.md</code>，
        浏览器控制台直接粘贴即可运行。
      </p>
    </section>

    <section>
      <h2>三、发牌体验优化说明</h2>
      <p>
        平台可通过发牌策略对新手前 N 局或指定场景做体验优化：在不改变整副牌构成的前提下，
        按设定的触发概率交换少量牌，使目标座位的期望胜率落在设定区间。
      </p>
      <ul>
        <li><strong>只换牌，不换牌堆。</strong>这局有几个炸弹、几张王与纯随机完全一致，改变的只是谁拿到。</li>
        <li><strong>置换完整留痕。</strong>所有换牌均记入 <code>swaps</code>（如「座位 0 的 C3 ⇄ 底牌的 JR」）供后台复盘核对。</li>
        <li><strong>频控与总开关保护。</strong>每条策略均受冷却窗口与单玩家每日配额约束，并有全局开关可一键切回纯随机发牌。</li>
      </ul>
    </section>

    <section>
      <h2>四、不会发生的事</h2>
      <ul>
        <li v-for="item in neverHappens" :key="item">{{ item }}</li>
      </ul>
    </section>

    <section>
      <h2>五、关于蛙币</h2>
      <p>
        蛙币仅用于站内对局底注与排名展示，不支持充值、不支持提现、不支持兑换任何实物或虚拟资产。
        每局开局扣除底注，结算按输赢增减；人机练习不消耗蛙币。
        这条设计保证体验优化始终停留在游戏平衡层面，不涉及用户的真实利益。
      </p>
    </section>
  </article>
</template>

<style scoped>
.rules {
  max-width: 760px;
  margin: 0 auto;
  padding: 40px 24px 80px;
  line-height: 1.75;
}

h1 {
  font-size: clamp(26px, 4.5vw, 34px);
  margin: 0 0 10px;
  letter-spacing: -0.01em;
  background: linear-gradient(180deg, #ffffff, #a9b8c8);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.lead {
  color: #8b94a3;
  margin: 0 0 36px;
}

section {
  animation: rise 0.5s cubic-bezier(0.22, 1, 0.36, 1) both;
}

section:nth-of-type(2) { animation-delay: 0.08s; }
section:nth-of-type(3) { animation-delay: 0.16s; }
section:nth-of-type(4) { animation-delay: 0.24s; }
section:nth-of-type(5) { animation-delay: 0.32s; }

@keyframes rise {
  from { opacity: 0; transform: translateY(16px); }
  to { opacity: 1; transform: translateY(0); }
}

h2 {
  font-size: 17px;
  margin: 40px 0 14px;
  padding-bottom: 8px;
  border-bottom: 1px dashed rgba(230, 181, 102, 0.25);
  color: #e6e9ef;
}

h2::before {
  content: '';
  display: inline-block;
  width: 8px;
  height: 16px;
  margin-right: 10px;
  border-radius: 3px;
  background: linear-gradient(180deg, var(--gold-hi, #f3d49a), var(--gold-deep, #cf9a45));
}

h3 {
  font-size: 14px;
  margin: 0 0 4px;
  color: #f0f2f6;
}

p {
  color: #a9b3c1;
  margin: 0 0 10px;
  font-size: 14px;
}

.steps {
  list-style: none;
  padding: 0;
  margin: 0;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.steps li {
  display: flex;
  gap: 14px;
  padding: 14px 16px;
  border-radius: 14px;
  background: rgba(18, 24, 32, 0.72);
  border: 1px solid rgba(255, 255, 255, 0.07);
  transition: transform 0.18s ease, border-color 0.18s ease;
}

.steps li:hover {
  border-color: rgba(230, 181, 102, 0.35);
}

.index {
  flex: none;
  width: 28px;
  height: 28px;
  border-radius: 9px;
  background: linear-gradient(160deg, var(--gold-hi, #f3d49a), var(--gold-deep, #cf9a45));
  color: #24170a;
  display: grid;
  place-items: center;
  font-size: 13px;
  font-weight: 700;
  margin-top: 2px;
}

.steps p {
  margin: 0;
}

ul {
  margin: 0;
  padding-left: 4px;
  list-style: none;
  color: #a9b3c1;
  font-size: 14px;
}

ul li {
  margin: 8px 0;
  padding-left: 22px;
  position: relative;
}

/* 普通列表：灰色圆点 */
ul li::before {
  content: '';
  position: absolute;
  left: 4px;
  top: 10px;
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #6b7484;
}

/* 「不会发生的事」用 ✕ */
section:nth-of-type(4) ul li::before {
  content: '✕';
  width: auto;
  height: auto;
  background: none;
  color: #f0857c;
  font-size: 12px;
  top: 2px;
}

ul li strong {
  color: #e8dfcb;
}

li {
  margin: 6px 0;
}

code {
  background: #161a21;
  border: 1px solid #232936;
  border-radius: 4px;
  padding: 1px 5px;
  font-size: 12px;
  color: var(--mint, #5ff2c0);
}

.code {
  background: #12151b;
  border: 1px solid rgba(95, 242, 192, 0.22);
  border-radius: 12px;
  padding: 16px 18px;
  overflow-x: auto;
  font-size: 12.5px;
  line-height: 1.7;
  color: #c9d1dc;
  box-shadow: inset 0 0 24px rgba(95, 242, 192, 0.04);
}

.note {
  font-size: 13px;
  color: #6b7484;
}

@media (prefers-reduced-motion: reduce) {
  section {
    animation: none;
  }
}
</style>
