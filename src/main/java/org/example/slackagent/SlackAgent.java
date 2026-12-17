package org.example.slackagent;

import com.slack.api.bolt.App;
import com.slack.api.bolt.AppConfig;
import com.slack.api.bolt.context.builtin.EventContext;
import com.slack.api.bolt.socket_mode.SocketModeApp;
import com.slack.api.methods.SlackApiException;
import com.slack.api.methods.response.conversations.ConversationsHistoryResponse;
import com.slack.api.model.event.AppMentionEvent;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class SlackAgent {

    private static final Logger log = LoggerFactory.getLogger(SlackAgent.class);
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    private static final Pattern MENTION_BOT = Pattern.compile("<@[A-Z0-9]+>");
    private static final Pattern GREET_COMMAND = Pattern.compile("(?i)^Say hello to (.+)$");
    private static final Pattern REPEAT_COMMAND = Pattern.compile("(?i)^Repeat$");
    private static final Pattern LOGS_COMMAND = Pattern.compile("(?i)^logs$");
    private static final Pattern ANALYZE_COMMAND = Pattern.compile("(?i)^analyze$");

    private final String botToken;
    private final String appToken;
    private final LokiClient lokiClient;
    private final ClaudeClient claudeClient;
    private SocketModeApp socketModeApp;

    public SlackAgent(@Value("${SLACK_BOT_TOKEN}") String botToken,
                      @Value("${SLACK_APP_TOKEN}") String appToken,
                      LokiClient lokiClient,
                      ClaudeClient claudeClient) {
        this.botToken = botToken;
        this.appToken = appToken;
        this.lokiClient = lokiClient;
        this.claudeClient = claudeClient;
    }

    @PostConstruct
    public void start() throws Exception {
        App app = new App(AppConfig.builder()
                .singleTeamBotToken(botToken)
                .build());

        app.event(AppMentionEvent.class, (payload, ctx) -> {
            String text = payload.getEvent().getText();
            log.debug("Received mention event: {}", text);
            AppMentionEvent event = payload.getEvent();
            String message = MENTION_BOT.matcher(text).replaceFirst("").trim();

            Matcher matcher = GREET_COMMAND.matcher(message);
            if (matcher.matches()) {
                log.info("Say hello to {}", message);
                ctx.say("hi " + matcher.group(1).trim());
            } else if (REPEAT_COMMAND.matcher(message).matches()) {
                ConversationsHistoryResponse history = ctx.client().conversationsHistory(request -> request
                        .channel(event.getChannel())
                        .latest(event.getTs())
                        .inclusive(false)
                        .limit(1));

                if (history.isOk() && !history.getMessages().isEmpty()) {
                    ctx.say(history.getMessages().get(0).getText());
                } else {
                    ctx.say("I couldn't find any mentions for you!");
                }
            } else if (LOGS_COMMAND.matcher(message).matches()) {
                List<String> lines = lokiClient.queryLogs("{app=\"demo\"}", 5);
                ctx.say(lines.isEmpty() ? "No logs found" : String.join("\n", lines));
            } else if (ANALYZE_COMMAND.matcher(message).matches()) {
                Optional<String> previous = previousMessage(ctx, event);
                if (previous.isEmpty()) {
                    ctx.say("Could not read previous message!");
                } else {
                    List<String> lines = lokiClient.searchLogs(previous.get(), 5);
                    ctx.say(lines.isEmpty()
                            ? "Could not find this text in the logs"
                            : "Founded in the logs:\n" + String.join("\n", lines));
                }
            } else if (ANALYZE_COMMAND.matcher(message).matches()) {
                executor.submit(() -> analyze(ctx, event));
            } else {
                log.info("Just say hello");
                ctx.say("hi");
            }
            return ctx.ack();
        });

        socketModeApp = new SocketModeApp(appToken, app);
        socketModeApp.startAsync();
    }

    private Optional<String> previousMessage(EventContext ctx, AppMentionEvent event)
            throws IOException, SlackApiException {
        ConversationsHistoryResponse history = ctx.client().conversationsHistory(request -> request
                .channel(event.getChannel())
                .latest(event.getTs())
                .inclusive(false)
                .limit(1));

        if (!history.isOk() || history.getMessages().isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(history.getMessages().get(0).getText());
    }

    private void analyze(EventContext ctx, AppMentionEvent event) {
        try {
            Optional<String> previous = previousMessage(ctx, event);
            if (previous.isEmpty()) {
                ctx.say("Could not read previous message!");
                return;
            }
            List<String> lines = lokiClient.searchLogs(previous.get(), 20);
            if (lines.isEmpty()) {
                ctx.say("Could not find this text in the logs!");
                return;
            }
            ctx.say(claudeClient.explain(previous.get(), lines));
        } catch (Exception e) {
            log.error("Error while analyzing", e);
        }
    }

    @PreDestroy
    public void stop() throws Exception {
        if (socketModeApp != null) {
            socketModeApp.stop();
        }
    }
}