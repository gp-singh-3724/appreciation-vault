# The Prompt Anchors

**Status:** Drafted 2026-09-08. Hindi needs a native check before Stage 0.
**Why this document exists:** `STRATEGY.md` §9 — "the highest-leverage design work in the
entire project." Everything about whether this product works runs through these five strings.

---

## 1. What they have to do

A contributor opens a link, has maybe two minutes, and may freeze at the sight of a text box.
Whatever they write has to survive being read by someone at their lowest, months later.

That reader will reject generic praise. Self-verification theory and Wood et al. (2009) both
show that people with low self-esteem actively push back on positive feedback — *"they were
just being polite," "they don't know the real me."* Adjectives are opinions, and opinions can be
argued with.

**What survives is a fact.** "You drove four hours and sat with me" happened. It cannot be
argued with. So the prompts have one job:

> **Get the contributor to describe an event, not a quality.**

There is no AI in this flow (`FEATURES.md` §1.2). The prompts, the field labels and the worked
examples are the entire mechanism.

### 1.1 The test for any prompt

> **If it can be answered with an adjective, it is broken.**

"What do you love about her?" → *"She's kind."* Broken.
"A time she showed up for you" → you cannot answer without a when and a what. Works.

---

## 2. The five anchors

Every prompt renders with **the recipient's real name**, never a pronoun — see §5.

The structure is fixed: **two fields, fact first, significance second.** The labels change per
anchor, because "What happened" is wrong for a remembered sentence.

---

### 1. A time Ananya showed up for you

| Field | Label | Hint |
| --- | --- | --- |
| 1 | What happened | Where were you, and what did she do? |
| 2 | What it meant | What would you want her to know about it now? |

> When my dad was in hospital you drove four hours and sat with me and didn't say anything,
> and that was the right thing.

**Why it works:** "showed up" cannot be answered in the abstract — it demands an occasion. This
is the highest-yield anchor and should be listed first.

---

### 2. Something Ananya is good at without realising it

| Field | Label | Hint |
| --- | --- | --- |
| 1 | When you noticed it | One time you saw her do it |
| 2 | What she's good at | Say it plainly |

> You remember what people tell you. Not the big things — the small ones. My sister's name.
> The exam I was dreading. It makes people feel held.

**Why the fields are inverted here.** This is the one trait-shaped anchor, so it is the one most
likely to produce *"she's a good listener"* and stop. Asking for the instance **first** forces
the event out before the trait can be named. Without that inversion this anchor should be cut.

**Why keep it at all:** it targets the self-verification gap most directly. Something the
recipient does not credit herself for is much harder to dismiss as flattery.

---

### 3. A moment with Ananya you still think about

| Field | Label | Hint |
| --- | --- | --- |
| 1 | The moment | When was it, and what happened? |
| 2 | Why it stayed with you | — |

> At Nani's funeral you said the thing everyone was thinking, and you said it kindly. I have
> thought about that a lot since.

**Why it works:** *"still think about"* selects for durability rather than pleasantness. Note
that the example is a funeral — the best messages are frequently not happy ones, and a prompt
that asked for a "happy memory" would have excluded it.

---

### 4. Something Ananya said that stuck with you

| Field | Label | Hint |
| --- | --- | --- |
| 1 | What she said | As close to her words as you can remember |
| 2 | When she said it, and why it mattered | — |

> You said "you don't have to decide tonight." I have used that sentence on about forty other
> people since, and I always say where I got it.

**Why it works:** it produces quotable material, and asking for near-verbatim words is the
strongest specificity forcing device in the set — you cannot paraphrase your way into a
generic answer.

---

### 5. Something that would have gone worse without Ananya

| Field | Label | Hint |
| --- | --- | --- |
| 1 | What she did | — |
| 2 | What might have happened otherwise | — |

> You told me to apply for it anyway. Twice. I had already decided not to. I got it in the end,
> and I don't think you know that was you.

**Why it works:** a counterfactual cannot be answered without naming the thing that could have
gone wrong. It also surfaces contributions the recipient genuinely does not know about, which
is the most valuable category of message in the whole product.

---

### 6. Something else

| Field | Label | Hint |
| --- | --- | --- |
| 1 | What happened | — |
| 2 | Why it mattered | — |

**Always present, always last, never the default.** Someone holding a message that fits none of
the five must not bounce. But it is an escape hatch, not an option — a blank pair of boxes is
what the other five exist to avoid.

---

## 3. Rules for writing more anchors later

- **Never use the word "appreciation."** It is abstract and it makes people write greeting-card
  copy.
- **Never reference the birthday** in the prompt itself. It pulls everything toward *"happy
  birthday, you're the best!"* — the exact failure mode the wedge occasion carries.
- **No superlatives in the prompt.** "Best", "most", "favourite" invite superlatives back.
- **Never ask why they love the person.** Pure trait bait.
- **Don't ask for something "nice" or "positive."** The funeral example above would fail that
  filter, and it is one of the best messages in this document.
- **Address the contributor about the recipient**, always in the second person to the
  contributor: *"a time she showed up for **you**."* Messages written *to* the recipient land
  harder than messages written *about* her.

---

## 4. The nudge — soft, mechanical, never blocking

No AI, so the check must be something a regex can do. Two rules:

1. Field 1 under about eight words → *"Can you say where you were, or roughly when this was?"*
2. The whole message matches only a small trait-word list (kind, sweet, amazing, best, wonderful,
   special, caring, lovely) with nothing else → *"What is one time you saw that?"*

**Both are nudges. Neither blocks submission, ever.**

> A generic message is worth more than no message.

A blocked contributor is a lost message, and the empty-box problem is a much bigger threat than
a mediocre entry. The nudge appears once, is dismissible, and never repeats.

**Length is a weak signal — do not lean on it.** "You said 'just come.' So I came." is eleven
words and is better than most long entries. The word count only ever triggers a question, never
a judgement.

### 4.1 The strongest lever is not a rule

**Show a real worked example beside the field, for the anchor they picked.** Modelling beats
instruction, and with AI off the table it is the best tool available.

Those examples must come from the Stage 0 corpus — real messages, anonymised, with permission.
This is the concrete reason `STRATEGY.md` §6 requires keeping every collected message tagged
with the prompt that produced it.

---

## 5. Always render the recipient's name

Not *"a time they showed up for you"* — **"a time Ananya showed up for you."**

Warmer, more concrete, and it eliminates an entire class of translation problem: Hindi, Punjabi
and Tamil all carry a formal/informal second person, and a contributor writing for a grandmother
needs a different register than one writing for a friend. Using the name sidesteps having to
pick one.

---

## 6. Translation

These are the most carefully-worded strings in the product. `DESIGN.md` §4.1 already requires
real translation rather than machine translation — that applies here above everywhere else.

**Draft Hindi, needing a native check:**

| # | Hindi |
| --- | --- |
| 1 | जब अनन्या ने आपका साथ दिया |
| 2 | अनन्या की कोई ख़ूबी जो उन्हें खुद नहीं दिखती |
| 3 | अनन्या के साथ का कोई पल जो आज भी याद आता है |
| 4 | अनन्या की कही कोई बात जो आपके मन में रह गई |
| 5 | कोई बात जो अनन्या के बिना और मुश्किल हो जाती |

### 6.1 Gender agreement — a real implementation trap

**Hindi verbs agree with gender.** The obvious translation of anchor 1 is *"जब अनन्या आपके साथ
खड़ी रहीं"* — but **खड़ी** is feminine. For a male recipient it must be **खड़े**. The same
applies to Punjabi and to several other languages you will reach.

Naively, this means storing a grammatical gender per recipient and shipping variants of every
string — unpleasant, and worse for anyone who does not want to declare one.

**There is a cleaner fix, and all five drafts above already use it:**

> **Restructure so the verb agrees with an inanimate noun rather than with the person.**

*"जब अनन्या ने आपका साथ दिया"* — **दिया** agrees with साथ (a masculine noun), not with Ananya.
Grammatical for any recipient, no gender field, no variants. Anchors 2–5 do the same, agreeing
with ख़ूबी, पल and बात respectively.

**Make this a standing rule for every translated string in the product**, not just these five.
It is far cheaper than the alternative and it avoids asking an intrusive question at signup.

---

## 7. What Stage 0 measures

Per anchor, across 20–30 collections:

- **Selection rate** — how often contributors pick it.
- **Completion rate** — how often picking it produces a submitted message.
- **Specificity** — does the message contain a concrete time, place or event? Hand-code this;
  at 30 collections it is an afternoon, and it is the number that matters most.
- **Recipient reaction** — which anchors produced the messages they went back to.

**Expect selection rate and quality to diverge**, and treat that as the headline finding rather
than a problem. An anchor everyone picks that yields adjectives is worse than one only a few
pick that yields the hospital message. If they diverge sharply, reorder the list — the first
anchor gets picked disproportionately, so the ordering is itself a lever.

---

## 8. A known gap

All five anchors assume closeness. Someone who has known the recipient for two years may have
nothing for *"a moment you still think about."*

For a birthday collection organised by a close friend this is mostly fine — contributors are
usually close. It becomes a real problem at Stage 2, when farewell and workplace occasions
arrive and half the contributors are colleagues. **A separate, shallower anchor set will be
needed then.** Do not try to make these five stretch that far.
