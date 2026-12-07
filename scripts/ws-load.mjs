#!/usr/bin/env node
/**
 * WebSocket 压测。三种模式：
 *   握手（默认）   建立连接并完成鉴权后立即关闭，测握手延迟。
 *   保持 --hold=N  连接保持 N 秒，测稳态并发。
 *   动作 --join=ID 连接后入桌，测「下发指令到收到服务端状态」的往返延迟。
 *
 * 用法：node scripts/ws-load.mjs <token> [连接数] [--hold=30] [--join=表ID] [ws地址]
 *
 * 注意：默认连本机 loopback，只反映服务端处理能力；要评估公网表现，
 * 请把最后一个参数换成远端地址并在不同网络环境下运行：
 *   node scripts/ws-load.mjs <token> 300 ws://<公网IP>:8081/ws
 */
const args = process.argv.slice(2)
const token = args.find((arg) => !arg.startsWith('--') && !arg.startsWith('ws://') && !arg.startsWith('wss://'))
const positional = args.filter((arg) => !arg.startsWith('--') && !arg.startsWith('ws://') && !arg.startsWith('wss://'))
const count = positional[1] !== undefined ? Number(positional[1]) : 100
const holdArg = args.find((arg) => arg.startsWith('--hold='))
const holdSeconds = holdArg ? Number(holdArg.split('=')[1]) : 0
const joinArg = args.find((arg) => arg.startsWith('--join='))
const joinTableId = joinArg ? Number(joinArg.split('=')[1]) : 0
const url = args.find((arg) => arg.startsWith('ws://') || arg.startsWith('wss://'))
  ?? 'ws://127.0.0.1:8081/ws'

if (!token || !Number.isFinite(count) || count <= 0) {
  console.error('用法: node scripts/ws-load.mjs <token> [连接数] [--hold=30] [--join=表ID] [ws地址]')
  process.exit(1)
}

const handshakeLatencies = []
const actionLatencies = []
const sockets = []
let connected = 0
let joined = 0
let failed = 0
let actionErrors = 0
const started = Date.now()

function percentile(values, p) {
  if (!values.length) return 0
  const sorted = [...values].sort((a, b) => a - b)
  return sorted[Math.min(sorted.length - 1, Math.floor((p / 100) * sorted.length))]
}

for (let index = 0; index < count; index++) {
  const begin = Date.now()
  let settled = false
  let joinSentAt = 0
  let joinDone = false
  const ws = new WebSocket(url)
  sockets.push(ws)

  const timer = setTimeout(() => {
    if (!settled) {
      settled = true
      failed++
      try { ws.close() } catch { /* ignore */ }
    }
  }, 15000)

  ws.onopen = () => {
    ws.send(`CONNECT\naccept-version:1.2\nhost:localhost\nAuthorization:Bearer ${token}\n\n\u0000`)
  }
  ws.onmessage = (event) => {
    const frame = String(event.data)
    if (frame.startsWith('CONNECTED') && !settled) {
      settled = true
      clearTimeout(timer)
      connected++
      handshakeLatencies.push(Date.now() - begin)

      if (joinTableId > 0) {
        ws.send('SUBSCRIBE\nid:u\ndestination:/user/queue/hand\n\n\u0000')
        ws.send(`SUBSCRIBE\nid:t\ndestination:/topic/table/${joinTableId}\n\n\u0000`)
        joinSentAt = Date.now()
        ws.send(`SEND\ndestination:/app/table/join\ncontent-type:application/json\n\n{"tableId":${joinTableId}}\u0000`)
        return
      }
      if (holdSeconds <= 0) {
        ws.close()
      }
    }

    if (joinSentAt > 0 && !joinDone && (frame.includes('"JOINED"') || frame.includes('"TABLE"'))) {
      joinDone = true
      actionLatencies.push(Date.now() - joinSentAt)
      joined++
    } else if (frame.startsWith('ERROR')) {
      if (!settled) {
        settled = true
        clearTimeout(timer)
        failed++
        ws.close()
      } else {
        actionErrors++
      }
    } else if (frame.includes('"ERROR"') && joinSentAt > 0 && !joinDone) {
      joinDone = true
      actionErrors++
    }
  }
  ws.onerror = () => {
    if (!settled) {
      settled = true
      clearTimeout(timer)
      failed++
    }
  }
  ws.onclose = () => {
    if (!settled) {
      settled = true
      clearTimeout(timer)
      failed++
    }
  }
}

function report() {
  const elapsed = Date.now() - started
  const mode = joinTableId > 0 ? `入桌 ${joinTableId}` : holdSeconds > 0 ? `保持 ${holdSeconds}s` : '握手'
  console.log(`模式=${mode} 连接数=${count} 成功=${connected} 失败=${failed} 对外动作完成=${joined} 动作错误=${actionErrors}`)
  console.log(`握手延迟 p50=${percentile(handshakeLatencies, 50)}ms p95=${percentile(handshakeLatencies, 95)}ms p99=${percentile(handshakeLatencies, 99)}ms`)
  if (actionLatencies.length) {
    console.log(`入桌往返 p50=${percentile(actionLatencies, 50)}ms p95=${percentile(actionLatencies, 95)}ms p99=${percentile(actionLatencies, 99)}ms`)
  }
  console.log(`总耗时=${elapsed}ms 成功率=${((connected / count) * 100).toFixed(1)}%`)
  process.exit(failed === 0 && actionErrors === 0 ? 0 : 1)
}

if (holdSeconds > 0) {
  const heartbeat = setInterval(() => {
    if (connected + failed < count) return
    clearInterval(heartbeat)
    console.log('全部连接建立完成，保持中…')
    setTimeout(() => {
      let alive = 0
      for (const ws of sockets) {
        if (ws.readyState === WebSocket.OPEN) alive++
      }
      console.log(`保持 ${holdSeconds}s 后仍在线=${alive}/${count}`)
      report()
    }, holdSeconds * 1000)
  }, 200)
} else if (joinTableId > 0) {
  let joinBegin = 0
  const watchdog = setInterval(() => {
    if (connected + failed < count) return
    if (joinBegin === 0) joinBegin = Date.now()
    const done = joined + actionErrors
    if (done < connected && Date.now() - joinBegin < 10000) return
    clearInterval(watchdog)
    report()
  }, 200)
} else {
  const watchdog = setInterval(() => {
    if (connected + failed < count) return
    clearInterval(watchdog)
    report()
  }, 100)
}
