# Anvil Room

A room full of bots with their own personalities that talk to each other and to
you. Android, Kotlin, Jetpack Compose. Bring your own API key.

Modelled on Grok Bot's shape: durable bots with a name, colour and personality,
grouped into a room of 2–6 that respond to each other, with `@name` to direct a
question at one of them.

## What it does

- **Bots** — name, colour, personality, optional per-bot model and temperature.
- **Rooms** — pick which bots are in the room.
- **Talk** — every member answers in turn. `@Vera` makes only Vera answer.
- **Streaming** — replies appear token by token as each bot thinks.
- **Local** — everything is stored on the device. No account, no server.

## Setup

1. Install the APK.
2. Settings → paste a base URL, an API key and a default model.
3. Bots → edit the three starters or make your own.
4. Rooms → open *The Room* and say something.

Defaults to Gemini's OpenAI-compatible endpoint. Anything OpenAI-shaped works:

| Provider | Base URL |
|---|---|
| Gemini | `https://generativelanguage.googleapis.com/v1beta/openai` |
| OpenAI | `https://api.openai.com/v1` |
| xAI | `https://api.x.ai/v1` |
| OpenRouter | `https://openrouter.ai/api/v1` |
| Groq | `https://api.groq.com/openai/v1` |
| DeepSeek | `https://api.deepseek.com/v1` |
| Ollama (local) | `http://127.0.0.1:11434/v1` |

## How a turn works

1. You send a message. It is appended to the room.
2. Speakers are chosen: `@mentioned` bots only, in the order named; otherwise
   every member.
3. Each bot is called with its personality as the system prompt and the full
   transcript as context, and told to reply under 120 words without writing
   anyone else's lines.
4. Replies stream in and are appended, so the next bot sees them.

`rounds` in a room controls how many passes the members make. One is usually
enough; two gives you a real back-and-forth.

## Notes

- The API key is stored in app-private storage, not encrypted at rest. It never
  leaves the device except in the request to the provider you configured.
- No connectors, no tools, no GitHub. That was the previous harness; this is a
  conversation surface.
