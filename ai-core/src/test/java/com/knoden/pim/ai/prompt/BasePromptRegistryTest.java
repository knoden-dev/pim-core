package com.knoden.pim.ai.prompt;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.prompt.PromptTemplate;

import java.util.HashMap;
import java.util.Map;
import java.util.NoSuchElementException;

import static org.junit.jupiter.api.Assertions.*;

class BasePromptRegistryTest {

    private TestPromptRegistry registry;

    /**
     * Minimal concrete implementation of BasePromptRegistry for testing.
     */
    private static class TestPromptRegistry extends BasePromptRegistry {
        private static Map<String, String> staticInitialPrompts;

        TestPromptRegistry(Map<String, String> initialPrompts) {
            super(); // This calls loadPrompts()
        }

        @Override
        protected Map<String, String> loadPrompts() {
            return staticInitialPrompts != null ? staticInitialPrompts : new HashMap<>();
        }
    }

    @BeforeEach
    void setUp() {
        Map<String, String> initial = new HashMap<>();
        initial.put("test.prompt", "Hello {name}!");
        TestPromptRegistry.staticInitialPrompts = initial;
        registry = new TestPromptRegistry(initial);
    }

    @Test
    void shouldLoadInitialPrompts() {
        assertTrue(registry.contains("test.prompt"));
        PromptTemplate template = registry.getPrompt("test.prompt");
        assertNotNull(template);
        assertEquals("Hello {name}!", template.getTemplate());
    }

    @Test
    void shouldRegisterNewPrompt() {
        registry.registerPrompt("new.prompt", "v1", "New template content");
        
        assertTrue(registry.contains("new.prompt"));
        assertEquals("New template content", registry.getPrompt("new.prompt").getTemplate());
        assertEquals("New template content", registry.getPrompt("new.prompt", "v1").getTemplate());
    }

    @Test
    void shouldUpdateLatestOnNewRegistration() {
        registry.registerPrompt("test.prompt", "v2", "Updated {name}!");
        
        assertEquals("Updated {name}!", registry.getPrompt("test.prompt").getTemplate());
        assertEquals("Updated {name}!", registry.getPrompt("test.prompt", "v2").getTemplate());
    }

    @Test
    void shouldThrowExceptionWhenPromptNotFound() {
        assertThrows(NoSuchElementException.class, () -> registry.getPrompt("non-existent"));
    }

    @Test
    void shouldDeregisterPrompt() {
        registry.registerPrompt("to.delete", "v1", "content");
        assertTrue(registry.contains("to.delete"));
        
        registry.deregisterPrompt("to.delete", "v1");
        // Note: deregistering a version doesn't necessarily remove 'latest' if it was the last one,
        // depending on the implementation details of deregisterPrompt in BasePromptRegistry.
        // BasePromptRegistry's current deregisterPrompt implementation just removes the specific key.
        assertThrows(NoSuchElementException.class, () -> registry.getPrompt("to.delete", "v1"));
    }
}
