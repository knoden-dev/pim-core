package com.knoden.pim.ai.skill;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.knoden.aisl.config.EnableAislSkills;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.vectorstore.pgvector.autoconfigure.PgVectorStoreAutoConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;

import java.beans.Introspector;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Verifies aisl-runtime's .aisl DSL files are directly and fully usable as Spring beans with no
 * PIM-side registry to keep in sync: this test discovers every generated skill bean from the
 * ApplicationContext itself (rather than checking a hand-maintained list), so a new .aisl file
 * is automatically covered the moment it's compiled — no PIM code change needed. Also confirms
 * each bean exposes exactly one declared action method, the invariant AislSkillAdapter's
 * reflective invocation relies on, and that its bean name is the decapitalized simple class name
 * (e.g. DiaristSkill -> "diaristSkill") — the convention domain-module callers rely on when they
 * reference a skill by its plain bean-name string. Also confirms AislInterceptor's
 * ChatClient.Builder dependency autoconfigures from a ChatModel bean alone (as it does in
 * AiConfiguration, where ChatModel is hand-built rather than autoconfigured by the Ollama
 * starter). Scoped narrowly to this concern — explicitly excludes DataSourceAutoConfiguration and
 * PgVectorStoreAutoConfiguration: pulling in spring-ai-starter-vector-store-pgvector (for the real
 * pimVectorStore/pimConversationMemoryStore beans in VectorStoreConfig, outside this test's
 * component-scan root) put spring-boot-starter-jdbc on the ai module's classpath, so any
 * @SpringBootApplication context here — even this narrow one, with no spring.datasource.* set —
 * would otherwise eagerly try to build a real HikariDataSource and fail.
 */
@SpringBootTest(classes = SkillWiringSmokeTest.TestConfig.class)
class SkillWiringSmokeTest {

    private static final String GENERATED_SKILL_PACKAGE = "com.knoden.aisl.generated.";

    @Autowired
    private ApplicationContext context;

    @Test
    void allGeneratedSkillBeansExposeExactlyOneActionMethod() {
        // Resolve types from bean-definition metadata only (allowFactoryBeanInit=false) rather
        // than context.getBeansOfType(Object.class), which would force-instantiate every bean in
        // the context — including unrelated lazy infrastructure beans (e.g. ChatClientAutoConfiguration's
        // chatClientBuilder) that this narrow test config never intends to fully wire up.
        ConfigurableListableBeanFactory beanFactory = ((ConfigurableApplicationContext) context).getBeanFactory();
        List<String> skillBeanNames = Arrays.stream(beanFactory.getBeanDefinitionNames())
                .filter(name -> {
                    Class<?> type = beanFactory.getType(name, false);
                    return type != null && type.getName().startsWith(GENERATED_SKILL_PACKAGE);
                })
                .toList();

        assertThat(skillBeanNames).as("expected at least one aisl-generated skill bean").isNotEmpty();

        skillBeanNames.forEach(beanName -> {
            Object bean = context.getBean(beanName);
            assertThat(beanName)
                    .as("bean name should be the decapitalized simple class name of %s", bean.getClass())
                    .isEqualTo(Introspector.decapitalize(bean.getClass().getSimpleName()));

            List<Method> actions = Arrays.stream(bean.getClass().getDeclaredMethods())
                    .filter(m -> !m.isSynthetic() && !m.isBridge())
                    .toList();
            assertThat(actions)
                    .as("bean '%s' should expose exactly one declared action method", beanName)
                    .hasSize(1);
        });
    }

    @SpringBootApplication(exclude = {DataSourceAutoConfiguration.class, PgVectorStoreAutoConfiguration.class})
    @EnableAislSkills(basePackages = "com.knoden.pim.ai.skill")
    static class TestConfig {
        @Bean
        ChatModel chatModel() {
            return mock(ChatModel.class);
        }

        // Jackson's own autoconfiguration needs spring-web's Jackson2ObjectMapperBuilder on the
        // classpath to fire; this narrow ai-module-only context doesn't have it, so
        // AislSkillAdapter's and DefaultOutputConverterFactory's ObjectMapper dependency needs a manual
        // bean here (the full PimApplication context gets one transitively, e.g. via
        // spring-shell-starter).
        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }

        // ConversationSkillGate scopes its state by profile; this context only checks wiring.
        @Bean
        com.knoden.pim.profile.CurrentProfile currentProfile() {
            return () -> "test-profile";
        }
    }
}
