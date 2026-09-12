/**
 * Records the contributor flow — the half of the product the Android tour could
 * not show, because it does not live on the phone.
 *
 * The story, in the order a real collection happens:
 *
 *   1. Kabir has already opened a collection for Ananya's birthday and shared
 *      one link. (The seed does this; `supabase/seed.sql` is the fixture.)
 *   2. Two of her people open that link, on no account at all, and write.
 *      They get different prompts, so they get different questions back.
 *   3. Kabir signs in — he is the only one who needs to — reads what came in,
 *      and approves it.
 *   4. The collection is sealed until her birthday.
 *
 * Run it with tools/demo/run-web-demo.sh, which brings up everything it needs.
 *
 * Output: frames/%05d.jpg at CAPTURE_FPS, plus timeline.json of caption marks.
 * Nothing here edits the product to make the demo look better: the captions are
 * burnt in afterwards by build-video.sh, over untouched screenshots.
 */

import { mkdir, rm, writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import { connect, evaluate, waitFor, click, clickUntil, type } from './cdp.mjs';

// 127.0.0.1, not localhost: see the `server.host` note in web/vite.config.ts.
const WEB = process.env.DEMO_WEB ?? 'http://127.0.0.1:5173';
const MAIL = process.env.DEMO_MAIL ?? 'http://127.0.0.1:54324';
const OUT = process.env.DEMO_OUT ?? '/tmp/av-web-demo';
const LINK_SECRET =
  'devsecretdevsecretdevsecretdevsecretdevsecretdevsecretdevsecret00';
const CAPTURE_FPS = 8;

/* ── the people, and what they write ──────────────────────────────────────
 * Invented, like the seed's fixtures. Deliberately NOT reusing the worked
 * example the form itself shows: a demo where the contributor copies the
 * placeholder proves nothing about whether the prompt works.
 */
const CONTRIBUTORS = [
  {
    name: 'Rohan',
    anchor: 'anchor.showed_up',
    caption: 'Rohan opens the link. No account, no app — he just writes.',
    whatHappened:
      'The week my father was in hospital you drove down every evening after work and sat with us in the corridor.',
    whyItMattered:
      'You never once made it feel like a favour. I think about that more than I have told you.',
  },
  {
    name: 'Priya',
    anchor: 'anchor.good_at',
    caption: 'Priya picks a different prompt — so she gets different questions.',
    whatHappened:
      'You notice the one person in a room who has gone quiet, and you always find a way to bring them back in.',
    whyItMattered:
      'I do not think you know you do it. It is why people feel safe around you.',
  },
];

/* ── recording ────────────────────────────────────────────────────────── */

const marks = [];
const frames = [];
let startedAt = 0;
let frameCount = 0;

function mark(label) {
  const t = (Date.now() - startedAt) / 1000;
  marks.push({ t, label });
  console.log(`  [${t.toFixed(1)}s] ${label}`);
}

/** A deliberate pause on something worth reading. */
async function hold(seconds, label) {
  if (label) mark(label);
  await new Promise((r) => setTimeout(r, seconds * 1000));
}

async function main() {
  await rm(OUT, { recursive: true, force: true });
  await mkdir(join(OUT, 'frames'), { recursive: true });

  const list = await (await fetch('http://127.0.0.1:9222/json/list')).json();
  const page = list.find((t) => t.type === 'page');
  if (!page) throw new Error('no page target — is Chrome running with --remote-debugging-port=9222?');
  const cdp = await connect(page.webSocketDebuggerUrl);
  await cdp.send('Page.enable');
  await cdp.send('Runtime.enable');
  // 1024x768, not the 1280x800 this started at. The product is a narrow
  // reading column by design, so a wider viewport does not show more of it —
  // it only adds dark margin and shrinks the type relative to the frame.
  await cdp.send('Emulation.setDeviceMetricsOverride', {
    width: 1024, height: 768, deviceScaleFactor: 1, mobile: false,
  });

  startedAt = Date.now();
  let capturing = true;
  const capture = (async () => {
    while (capturing) {
      const began = Date.now();
      try {
        // A 2.5s ceiling, not the client default of 15s. Page.captureScreenshot
        // can hang — mid-navigation, or while the renderer is busy — and on the
        // default timeout that hang became one frame held for 15.1 seconds, so
        // the recording froze on an empty form and missed a contributor typing
        // his entire message. A stall should cost one frame, not a segment.
        const { data } = await cdp.send(
          'Page.captureScreenshot',
          { format: 'jpeg', quality: 82, captureBeyondViewport: false },
          2_500,
        );
        const name = String(frameCount++).padStart(5, '0');
        await writeFile(join(OUT, 'frames', `${name}.jpg`), Buffer.from(data, 'base64'));
        // Stamp every frame. A screenshot over CDP takes anywhere from 60ms to
        // 400ms depending on what the page is doing, so CAPTURE_FPS is a target
        // and never what actually happened — stitching at a nominal rate makes
        // the busy parts race and the still parts crawl. The build step reads
        // these and gives each frame its true duration.
        frames.push({ file: `${name}.jpg`, t: (began - startedAt) / 1000 });
      } catch {
        /* a navigation mid-capture drops one frame; the next one lands. */
      }
      const spent = Date.now() - began;
      await new Promise((r) => setTimeout(r, Math.max(0, 1000 / CAPTURE_FPS - spent)));
    }
  })();

  try {
    await runFlow(cdp);
  } finally {
    capturing = false;
    await capture;
    await writeFile(
      join(OUT, 'timeline.json'),
      JSON.stringify(
        { captureFps: CAPTURE_FPS, width: 1024, height: 768, count: frameCount, marks, frames },
        null,
        2,
      ),
    );
    cdp.close();
  }
  console.log(`\n${frameCount} frames, ${marks.length} marks -> ${OUT}`);
}

/* ── the local mail catcher ───────────────────────────────────────────────
 * The organizer signs in for real. A magic link cannot be forged from outside
 * the browser — it is PKCE, and the verifier cookie belongs to whichever origin
 * asked for the link — so the demo asks for one and then reads the mail, which
 * is what a person does.
 */

async function mailList() {
  const res = await fetch(`${MAIL}/api/v1/messages?limit=5`);
  if (!res.ok) throw new Error(`mail catcher at ${MAIL} returned ${res.status}`);
  return (await res.json()).messages ?? [];
}

/** Identity of the newest mail, so a new one can be told from an old one. */
async function latestMailAt() {
  const [newest] = await mailList();
  return newest?.ID ?? null;
}

async function waitForMagicLink(previousId, { timeout = 25_000 } = {}) {
  const deadline = Date.now() + timeout;
  while (Date.now() < deadline) {
    const [newest] = await mailList();
    if (newest && newest.ID !== previousId) {
      const full = await (await fetch(`${MAIL}/api/v1/message/${newest.ID}`)).json();
      const body = `${full.HTML ?? ''}\n${full.Text ?? ''}`;
      const url = (body.match(/https?:\/\/[^\s"<>]+/g) ?? [])
        .map((u) => u.replace(/&amp;/g, '&'))
        .find((u) => u.includes('/auth/v1/verify'));
      if (url) return url;
      throw new Error(`mail "${newest.Subject}" carries no verify link`);
    }
    await new Promise((r) => setTimeout(r, 400));
  }
  throw new Error('no sign-in mail arrived');
}

/* ── the flow ─────────────────────────────────────────────────────────── */

async function runFlow(cdp) {
  // ── 1. the ask ────────────────────────────────────────────────────────
  await cdp.send('Page.navigate', { url: `${WEB}/c/${LINK_SECRET}` });
  await waitFor(cdp, `document.querySelectorAll('input[type=radio]').length >= 5`, {
    label: 'the contributor link opens',
  });
  await hold(4, 'One link. Kabir is collecting messages for Ananya.');
  await hold(3.5, 'Six prompts, because "write something nice" gets nothing back.');

  // ── 2. two people write ───────────────────────────────────────────────
  for (const person of CONTRIBUTORS) {
    await writeOne(cdp, person);
  }

  // ── 3. the organizer signs in ─────────────────────────────────────────
  await cdp.send('Page.navigate', { url: `${WEB}/o/signin` });
  await waitFor(cdp, `document.querySelector('#email')`, { label: 'sign-in' });
  await hold(3.5, 'Only the organizer needs an account. The writers never did.');
  const before = await latestMailAt();
  await type(cdp, '#email', 'organizer@example.test');
  await click(cdp, 'button');
  await hold(3, 'A link, not a password.');

  const magic = await waitForMagicLink(before);
  await cdp.send('Page.navigate', { url: magic });
  await waitFor(cdp, `!location.pathname.startsWith('/o/signin')`, {
    label: 'organizer signed in',
    timeout: 25_000,
  });
  await hold(3, 'Kabir is in.');

  // ── 4. he reads what came in ──────────────────────────────────────────
  const collectionUrl = await openReview(cdp);
  await hold(5, 'Every message is read by a person before it is ever shown.');
  await approveAll(cdp);
  await hold(3, 'Approved, every one.');

  // Close on the date, not on the moderation queue. The collection page is the
  // only screen that states the whole promise in one line — who it is for, when
  // it opens, and in whose timezone.
  await cdp.send('Page.navigate', { url: collectionUrl });
  await waitFor(cdp, `document.readyState === 'complete'`);
  await new Promise((r) => setTimeout(r, 1200));
  await hold(6, 'Sealed until her birthday, in her own timezone.');
}

async function writeOne(cdp, person) {
  await cdp.send('Page.navigate', { url: `${WEB}/c/${LINK_SECRET}` });
  await waitFor(cdp, `document.querySelector('input[value="${person.anchor}"]')`);
  // The form keeps an unsent draft in localStorage on purpose — a contributor
  // who closes the tab mid-sentence gets her words back. For a recording that
  // means the previous person's draft is restored into this person's form, so
  // clear it and reload. Removing this line is how the second contributor ends
  // up submitting the first one's message.
  await evaluate(cdp, `localStorage.clear()`);
  await cdp.send('Page.navigate', { url: `${WEB}/c/${LINK_SECRET}` });
  await waitFor(cdp, `document.querySelector('input[value="${person.anchor}"]')`);
  await hold(3, person.caption);

  // clickUntil, not click: the radios are in the server-rendered HTML before
  // Svelte has attached to them, and a click that lands first silently checks
  // nothing and opens nothing.
  await clickUntil(
    cdp,
    `input[value="${person.anchor}"]`,
    `document.querySelector('#what-happened')`,
    { label: `fields open for ${person.anchor}` },
  );
  // Log the two questions this anchor actually produced. If every anchor came
  // back with the same pair, the five prompts would be decoration — so this is
  // the one thing in the tour worth printing to the console as well.
  const asked = await evaluate(
    cdp,
    `[document.querySelector('#what-happened-hint'), document.querySelector('#why-it-mattered-hint')]
       .map(e => e?.textContent.trim() ?? '?').join('  /  ')`,
  );
  console.log(`      asked: ${asked}`);
  await hold(2.5, 'The prompt decides which two questions come back.');

  await type(cdp, '#what-happened', person.whatHappened);
  await hold(1, null);
  await type(cdp, '#why-it-mattered', person.whyItMattered);
  await hold(3, 'Two fields, so the specific part cannot be skipped.');
  await type(cdp, '#author-name', person.name);

  // One caption from the click through the confirmation, marked BEFORE the
  // click. Two things had to be true at once here: the previous caption (about
  // the two fields) must not still be on screen once the form is gone, and the
  // replacement must not flash. Marking after the send gave a 0.2s caption on a
  // local round trip; marking before, with wording that holds both while it is
  // sending and once it has sent, gives one caption over one continuous beat.
  mark(`${person.name} sends it — and can still take it back.`);
  await click(cdp, 'button.primary');
  // `section.sent` is SentPanel, which renders only from `form.sent` — i.e. only
  // once the server has the message. The first version of this waited for
  // /thank|sent|with/ in the page text instead, which matched the anchor label
  // "Something Ananya said that stuck WITH you" and therefore passed instantly,
  // every time, while the form sat there unsubmitted. An assertion that cannot
  // fail is worse than none: it recorded a clean-looking tour of nothing.
  await waitFor(cdp, `document.querySelector('section.sent')`, {
    label: `${person.name}'s message reaches the server`,
    timeout: 20_000,
  });
  // No new mark: the one from before the click carries this screen too.
  await hold(3.5);
}

async function openReview(cdp) {
  await cdp.send('Page.navigate', { url: `${WEB}/o` });
  await waitFor(cdp, `document.readyState === 'complete'`);
  await new Promise((r) => setTimeout(r, 900));
  await hold(3, "Kabir's collection, with what has arrived.");
  // Find the review link rather than hardcoding the collection uuid.
  const href = await evaluate(
    cdp,
    `(() => {
      const a = [...document.querySelectorAll('a')].find(a => /review|read|message/i.test(a.textContent) || /\\/review$/.test(a.getAttribute('href') ?? ''));
      return a?.getAttribute('href') ?? null;
    })()`,
  );
  const target = href ?? '/o/c/cccccccc-0000-0000-0000-00000000c001/review';
  const reviewUrl = new URL(target, WEB).toString();
  await cdp.send('Page.navigate', { url: reviewUrl });
  await waitFor(cdp, `document.readyState === 'complete'`);
  await new Promise((r) => setTimeout(r, 900));
  return reviewUrl.replace(/\/review\/?$/, '');
}

async function approveAll(cdp) {
  for (let i = 0; i < 6; i += 1) {
    const approved = await evaluate(
      cdp,
      `(() => {
        const b = [...document.querySelectorAll('button,input[type=submit]')]
          .find(b => /approve|keep|publish|include/i.test(b.textContent || b.value || ''));
        if (!b) return false;
        b.scrollIntoView({ block: 'center', behavior: 'instant' });
        b.click();
        return true;
      })()`,
    );
    if (!approved) break;
    await new Promise((r) => setTimeout(r, 1400));
  }
}

await main();
