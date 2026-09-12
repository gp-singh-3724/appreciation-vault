/**
 * A minimal Chrome DevTools Protocol client, with no dependencies.
 *
 * Node 22+ ships a global WebSocket, which is the only thing a CDP client
 * actually needs. `npm i puppeteer` would pull ~170 MB and its own Chromium to
 * do what 150 lines do here, and the demo scripts are committed — a dependency
 * in tools/ is a dependency the next person has to install before they can
 * reproduce the tour.
 *
 * Everything here exists to serve tools/demo/web-demo.mjs. Two design choices
 * come straight out of the six takes the Android tour cost:
 *
 *   1. `click()` resolves a real element and scrolls it into view before doing
 *      anything to it. The Android helper picked the smallest matching node,
 *      which meant it kept tapping a <label> instead of the field next to it.
 *   2. Every action asserts its own result. A demo that silently does nothing
 *      records perfectly and is worthless — `uiautomator` only reports visible
 *      nodes, so three takes were spent tapping a button below the fold.
 */

const DEFAULT_TIMEOUT = 15_000;

export async function connect(wsUrl) {
  const ws = new WebSocket(wsUrl);
  const pending = new Map();
  const listeners = new Map();
  let nextId = 1;

  await new Promise((resolve, reject) => {
    ws.addEventListener('open', resolve, { once: true });
    ws.addEventListener('error', () => reject(new Error(`cannot connect to ${wsUrl}`)), {
      once: true,
    });
  });

  ws.addEventListener('message', (event) => {
    const msg = JSON.parse(event.data);
    if (msg.id !== undefined) {
      const slot = pending.get(msg.id);
      if (!slot) return;
      pending.delete(msg.id);
      if (msg.error) slot.reject(new Error(`${msg.error.message} (${JSON.stringify(msg.error)})`));
      else slot.resolve(msg.result);
      return;
    }
    const handlers = listeners.get(msg.method);
    if (handlers) for (const h of handlers) h(msg.params);
  });

  function send(method, params = {}, timeout = DEFAULT_TIMEOUT) {
    const id = nextId++;
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => {
        pending.delete(id);
        reject(new Error(`${method} timed out after ${timeout}ms`));
      }, timeout);
      pending.set(id, {
        resolve: (v) => { clearTimeout(timer); resolve(v); },
        reject: (e) => { clearTimeout(timer); reject(e); },
      });
      ws.send(JSON.stringify({ id, method, params }));
    });
  }

  function on(method, handler) {
    if (!listeners.has(method)) listeners.set(method, new Set());
    listeners.get(method).add(handler);
    return () => listeners.get(method).delete(handler);
  }

  return { send, on, close: () => ws.close() };
}

/** Evaluate an expression in the page and return its value by JSON. */
export async function evaluate(cdp, expression) {
  const { result, exceptionDetails } = await cdp.send('Runtime.evaluate', {
    expression,
    returnByValue: true,
    awaitPromise: true,
  });
  if (exceptionDetails) {
    throw new Error(`evaluate failed: ${exceptionDetails.text} — ${expression.slice(0, 120)}`);
  }
  return result.value;
}

/**
 * Wait until `expression` is truthy. The unit of patience for everything here:
 * never sleep hoping a page has caught up, wait for the thing itself.
 */
export async function waitFor(cdp, expression, { timeout = DEFAULT_TIMEOUT, label } = {}) {
  const deadline = Date.now() + timeout;
  let last;
  while (Date.now() < deadline) {
    try {
      last = await evaluate(cdp, `!!(${expression})`);
      if (last) return true;
    } catch (error) {
      last = error.message;
    }
    await new Promise((r) => setTimeout(r, 120));
  }
  throw new Error(`waitFor timed out: ${label ?? expression} (last: ${last})`);
}

/** Centre of a selector's client rect, after scrolling it into view. */
export async function centreOf(cdp, selector) {
  const box = await evaluate(
    cdp,
    `(() => {
      const el = document.querySelector(${JSON.stringify(selector)});
      if (!el) return null;
      el.scrollIntoView({ block: 'center', inline: 'center', behavior: 'instant' });
      const r = el.getBoundingClientRect();
      if (r.width === 0 || r.height === 0) return null;
      return { x: r.left + r.width / 2, y: r.top + r.height / 2, w: r.width, h: r.height };
    })()`,
  );
  if (!box) throw new Error(`no visible element for ${selector}`);
  return box;
}

/**
 * Click a selector — scrolled into view first, so whatever is being clicked is
 * actually on screen in the recording.
 *
 * This dispatches a DOM click rather than synthetic CDP mouse events.
 * `Input.dispatchMouseEvent` is the more faithful thing to do and it is what
 * this originally did, but in this setup Chrome drops those events entirely:
 * aimed at a 14px radio whose centre `elementFromPoint` confirms, with and
 * without the `buttons` field, the radio stays unchecked. A DOM click drives the
 * same handlers — Svelte does not inspect `isTrusted`, and a click on a submit
 * button submits its form — and the screenshots are identical either way,
 * because no cursor is drawn in them.
 *
 * The scroll is not cosmetic. Three takes of the Android tour were lost to a
 * button below the fold, and a demo that interacts with something off screen is
 * a demo of nothing.
 */
export async function click(cdp, selector) {
  await waitFor(cdp, `document.querySelector(${JSON.stringify(selector)})`, {
    label: `element ${selector}`,
  });
  const box = await centreOf(cdp, selector);
  // Let the scroll settle so the frame captured next shows the target in place.
  await new Promise((r) => setTimeout(r, 200));
  const clicked = await evaluate(
    cdp,
    `(() => {
      const el = document.querySelector(${JSON.stringify(selector)});
      if (!el) return false;
      if (el.disabled) return 'disabled';
      el.click();
      return true;
    })()`,
  );
  if (clicked === 'disabled') throw new Error(`${selector} is disabled`);
  if (!clicked) throw new Error(`${selector} vanished before it could be clicked`);
  return box;
}

/**
 * Click, and keep clicking, until `condition` holds.
 *
 * For a server-rendered page that hydrates: the control is in the HTML before
 * Svelte has attached to it, so an early click lands on an element that has no
 * handler yet and silently does nothing. Rather than sleep and hope, this
 * verifies the outcome it wanted and tries again if it did not happen.
 */
export async function clickUntil(cdp, selector, condition, { attempts = 6, label } = {}) {
  for (let i = 0; i < attempts; i += 1) {
    await click(cdp, selector);
    try {
      await waitFor(cdp, condition, { timeout: 2_500, label });
      return;
    } catch {
      /* not yet — hydration, or a re-render that replaced the node. */
    }
  }
  throw new Error(`clickUntil gave up after ${attempts} clicks on ${selector}: ${label ?? condition}`);
}

/**
 * Type into a selector at a readable pace. Chunked rather than per-character:
 * a viewer cannot tell the difference at 3 characters a tick, and 600 separate
 * CDP round-trips for one paragraph takes longer than the segment it is in.
 */
export async function type(cdp, selector, text, { chunk = 3, delay = 28 } = {}) {
  await waitFor(cdp, `document.querySelector(${JSON.stringify(selector)})`, {
    label: `field ${selector}`,
  });
  await centreOf(cdp, selector);
  await evaluate(cdp, `document.querySelector(${JSON.stringify(selector)}).focus()`);
  for (let i = 0; i < text.length; i += chunk) {
    await cdp.send('Input.insertText', { text: text.slice(i, i + chunk) });
    await new Promise((r) => setTimeout(r, delay));
  }
  const got = await evaluate(
    cdp,
    `document.querySelector(${JSON.stringify(selector)}).value`,
  );
  if (got !== text) {
    throw new Error(
      `typing into ${selector} did not land.\n  wanted: ${JSON.stringify(text)}\n  got:    ${JSON.stringify(got)}`,
    );
  }
}
