import { useEffect, useRef, useState } from 'react';
import { loadAuthToken } from './auth';
import { loadSettings } from './settings';
import type { RealtimeUpdateEvent } from '../types/taskmesh';

/**
 * Subscribes to /api/v1/stream/events over authenticated fetch ReadableStream SSE
 * and invokes onEvent whenever the API or scaled workers publish an update via Redis.
 */
export function useRealtimeEvents(onEvent?: (event: RealtimeUpdateEvent) => void): {
  connected: boolean;
  lastEvent: RealtimeUpdateEvent | null;
} {
  const [connected, setConnected] = useState(false);
  const [lastEvent, setLastEvent] = useState<RealtimeUpdateEvent | null>(null);
  const callbackRef = useRef(onEvent);
  callbackRef.current = onEvent;

  useEffect(() => {
    let disposed = false;
    let controller: AbortController | null = null;
    let reconnectTimer: number | null = null;

    async function connect() {
      const token = loadAuthToken();
      if (!token || disposed) {
        return;
      }
      controller = new AbortController();
      const { apiBaseUrl } = loadSettings();

      try {
        const res = await fetch(`${apiBaseUrl}/api/v1/stream/events`, {
          headers: {
            Authorization: `Bearer ${token}`,
            Accept: 'text/event-stream',
          },
          signal: controller.signal,
        });

        if (!res.ok || !res.body) {
          throw new Error(`SSE HTTP ${res.status}`);
        }
        if (!disposed) {
          setConnected(true);
        }

        const reader = res.body.getReader();
        const decoder = new TextDecoder('utf-8');
        let buffer = '';

        while (!disposed) {
          const { done, value } = await reader.read();
          if (done) break;
          buffer += decoder.decode(value, { stream: true });

          const blocks = buffer.split('\n\n');
          buffer = blocks.pop() ?? '';

          for (const block of blocks) {
            const lines = block.split('\n');
            let eventName = 'message';
            const dataParts: string[] = [];

            for (const line of lines) {
              if (line.startsWith('event:')) {
                eventName = line.slice(6).trim();
              } else if (line.startsWith('data:')) {
                dataParts.push(line.slice(5).trim());
              }
            }

            if (eventName === 'taskmesh-update' && dataParts.length > 0) {
              try {
                const parsed = JSON.parse(dataParts.join('\n')) as RealtimeUpdateEvent;
                if (!disposed) {
                  setLastEvent(parsed);
                  callbackRef.current?.(parsed);
                }
              } catch {
                // ignore malformed frame
              }
            }
          }
        }
      } catch {
        // reconnect smoothly below unless unmounted
      } finally {
        if (!disposed) {
          setConnected(false);
          reconnectTimer = window.setTimeout(() => {
            void connect();
          }, 3000);
        }
      }
    }

    void connect();

    return () => {
      disposed = true;
      if (reconnectTimer !== null) {
        window.clearTimeout(reconnectTimer);
      }
      controller?.abort();
    };
  }, []);

  return { connected, lastEvent };
}
