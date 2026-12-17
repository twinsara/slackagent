# Slack Log Agent

A Slack agent built with Java 21 and Spring Boot. When mentioned in a channel, it can read the previous message, search for it in the application logs stored in Loki, and ask an LLM (Claude) to explain the most likely cause of the error.

This is a learning project. It runs locally and uses Slack Socket Mode, so no public URL is needed.

## Status

| Feature | Status |
|---|---|
| Slack connection (Socket Mode) and mention handling | Tested |
| Reading the previous message in the channel | Tested |
| Querying and searching Loki (LogQL) from Java | Tested |
| LLM analysis with Claude (`ClaudeClient`) | **Implemented, not tested end to end** |

The Claude integration is written against the Anthropic Messages API documentation, but I have not been able to run it against the real API because it requires paid API credit. Everything before that step has been tested.

## Commands

Mention the bot in a channel where it has been invited:

| Command | What it does |
|---|---|
| `@bot Say hello to <name>` | Replies "hi <name>" |
| `@bot Repeat` | Repeats the previous message in the channel |
| `@bot logs` | Shows the latest log lines from Loki |
| `@bot analyze` | Takes the previous message, searches for it in Loki, and asks Claude to explain the cause |
| anything else | Replies "hi" |

Commands are case insensitive.

## How it works

1. Slack sends an `app_mention` event to the app over a WebSocket (Socket Mode).
2. The handler strips the bot mention and matches the rest against the commands above using regular expressions.
3. For `analyze`, the handler acknowledges the event immediately, because Slack expects a response within 3 seconds, and the slow work runs in a virtual thread.
4. That thread reads the previous message with `conversations.history`, queries Loki with `query_range` using a LogQL line filter, and sends the matching lines to Claude.
5. The answer is posted back to the channel. If something fails, the bot replies with a short error message and the details are written to the application log.

## Requirements

- Java 21 and Maven
- Podman or Docker with compose
- A Slack app with Socket Mode enabled
- An Anthropic API key (only needed for the Claude analysis step)

## Slack app setup

1. Create an app at https://api.slack.com/apps.
2. Enable Socket Mode and generate an app-level token (`xapp-...`) with the `connections:write` scope.
3. Add these bot token scopes: `app_mentions:read`, `chat:write`, `channels:history`.
4. Subscribe to the `app_mention` bot event.
5. Install the app to your workspace and invite it to a channel with `/invite @<app name>`.

## Run it

Start Loki:

```bash
podman-compose up -d
curl http://localhost:3100/ready
```

Push a test log line:

```bash
curl -X POST http://localhost:3100/loki/api/v1/push \
  -H "Content-Type: application/json" \
  -d "{\"streams\":[{\"stream\":{\"app\":\"demo\"},\"values\":[[\"$(date +%s%N)\",\"ERROR PaymentService timeout after 30s\"]]}]}"
```

Set the environment variables and start the app:

```bash
export SLACK_BOT_TOKEN=xoxb-...
export SLACK_APP_TOKEN=xapp-...
export ANTHROPIC_API_KEY=sk-ant-...   # optional, only for the analyze command
mvn spring-boot:run
```

The app starts without an API key. Without a valid key, the `analyze` command fails while the other commands keep working.

Then, in Slack, write `ERROR PaymentService timeout after 30s` and right after it `@bot analyze`.

## Secrets

No secrets are stored in the repository. Tokens are read from environment variables, and local IDE configuration is excluded in `.gitignore`.

## Limitations

- Loki queries only look at the last hour by default and return a limited number of lines.
- The Loki stream selector is currently hardcoded to `{app="demo"}`.
- The search is a plain text match on the previous message, so it works best with short, distinctive error lines.
- Command parsing uses regular expressions. Understanding the logs is left to the LLM step only.

## Ideas for next steps

- Let the LLM decide which logs to query, using tool use.
- Choose the LLM provider by configuration, behind a common interface (for example a local model with Ollama).
- Add unit tests with a fake HTTP server for the Loki and Claude clients.