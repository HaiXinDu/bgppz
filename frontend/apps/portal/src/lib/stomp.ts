import { Client, type IMessage } from '@stomp/stompjs'
import { onUnmounted, ref } from 'vue'
import { currentToken, isLoggedIn } from './auth'

export function useStompChannel<T>(destination: string, onMessage: (payload: T) => void) {
  const connected = ref(false)
  let client: Client | null = null

  function connect() {
    if (!isLoggedIn() || client) return
    const proto = window.location.protocol === 'https:' ? 'wss:' : 'ws:'
    const token = currentToken()
    const instance = new Client({
      brokerURL: `${proto}//${window.location.host}/ws`,
      connectHeaders: token ? { Authorization: `Bearer ${token}` } : {},
      reconnectDelay: 4000,
      onConnect: () => {
        connected.value = true
        instance.subscribe(destination, (frame: IMessage) => {
          try {
            const payload = JSON.parse(frame.body) as T
            onMessage(payload)
          } catch {
            // ignore malformed payload
          }
        })
      },
      onDisconnect: () => {
        connected.value = false
      },
      onWebSocketClose: () => {
        connected.value = false
      }
    })
    instance.activate()
    client = instance
  }

  function disconnect() {
    connected.value = false
    if (client) {
      void client.deactivate()
      client = null
    }
  }

  onUnmounted(disconnect)

  return {
    connected,
    connect,
    disconnect
  }
}
