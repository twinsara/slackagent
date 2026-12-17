package org.example.slackagent;

import com.slack.api.bolt.App;
import com.slack.api.bolt.AppConfig;
import com.slack.api.bolt.socket_mode.SocketModeApp;
import com.slack.api.methods.response.conversations.ConversationsHistoryResponse;
import com.slack.api.model.event.AppMentionEvent;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class SlackAgent {

    private static final Logger log = LoggerFactory.getLogger(SlackAgent.class);
    private final String botToken;
    private final String appToken;
    private SocketModeApp socketModeApp;

    private static final Pattern MENTION_BOT = Pattern.compile("<@[A-Z0-9]+>");
    private static final Pattern GREET_COMMAND = Pattern.compile("(?i)^Say hello to (.+)$");
    private static final Pattern REPEAT_COMMAND = Pattern.compile("(?i)^Repeat$");

    public SlackAgent(@Value("${SLACK_BOT_TOKEN}") String botToken,
                      @Value("${SLACK_APP_TOKEN}") String appToken) {
        this.botToken = botToken;
        this.appToken = appToken;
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
            } else {
                log.info("Just say hello");
                ctx.say("hi");
            }
            return ctx.ack();
        });

        socketModeApp = new SocketModeApp(appToken, app);
        socketModeApp.startAsync();
    }

    @PreDestroy
    public void stop() throws Exception {
        if (socketModeApp != null) {
            socketModeApp.stop();
        }
    }
}