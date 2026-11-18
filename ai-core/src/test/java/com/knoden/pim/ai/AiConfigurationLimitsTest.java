package com.knoden.pim.ai;

import com.knoden.pim.profile.ProfileContext;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Every backend's chat model is the limited one, so no request gets past the day's limits. */
class AiConfigurationLimitsTest {

    private final AiConfiguration configuration = new AiConfiguration();

    AiConfigurationLimitsTest() {
        ReflectionTestUtils.setField(configuration, "model", "gemma4:latest");
        ReflectionTestUtils.setField(configuration, "numPredict", 4096);
        ReflectionTestUtils.setField(configuration, "temperature", 0.1);
        ReflectionTestUtils.setField(configuration, "numCtx", 16384);
        ReflectionTestUtils.setField(configuration, "readTimeout", java.time.Duration.ofMinutes(1));
        ReflectionTestUtils.setField(configuration, "baseUrl", "http://localhost:11434");
        ReflectionTestUtils.setField(configuration, "remoteBaseUrl", "http://remote.invalid");
        ReflectionTestUtils.setField(configuration, "remoteApiKey", "not-a-key");
        ReflectionTestUtils.setField(configuration, "remoteModel", "gpt-oss:20b");
    }

    private static <T> ObjectProvider<T> none(Class<T> type) {
        return new StaticListableBeanFactory().getBeanProvider(type);
    }

    @Test
    void theHostedModel_isLimited() {
        ChatModel chat = configuration.chatModel(configuration.ollamaApi(),
                configuration.chatModelChoice(), none(UserAiKeys.class), configuration.aiUsageCounter(none(AiUsageLimits.class)));

        assertThat(chat).isInstanceOf(LimitedChatModel.class);
        assertThat(((LimitedChatModel) chat).delegate()).isInstanceOf(ChosenModelChatModel.class);
    }

    @Test
    void theRemoteModel_isLimited() {
        ChatModel chat = configuration.remoteChatModel(none(RemoteAiKey.class),
                configuration.aiUsageCounter(none(AiUsageLimits.class)));

        assertThat(chat).isInstanceOf(LimitedChatModel.class);
        assertThat(((LimitedChatModel) chat).delegate()).isInstanceOf(RemoteModelChatModel.class);
    }

    @Test
    void theEditionsLimits_winOverTheConfiguredOnes() {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("limits", new AiUsageLimits() {
            @Override public int perPersonPerDay() { return 0; }
            @Override public int totalPerDay() { return 0; }
        });
        ReflectionTestUtils.setField(configuration, "totalPerDay", 1);

        AiUsageCounter edition = configuration.aiUsageCounter(beans.getBeanProvider(AiUsageLimits.class));
        AiUsageCounter configured = configuration.aiUsageCounter(none(AiUsageLimits.class));

        ProfileContext.runAs("alice", () -> {
            edition.take("alice");
            edition.take("alice");
            configured.take("alice");
            assertThatThrownBy(() -> configured.take("alice")).isInstanceOf(UserAiServiceProblem.class);
        });
    }
}
