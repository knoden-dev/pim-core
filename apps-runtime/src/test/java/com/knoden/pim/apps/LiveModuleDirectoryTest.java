package com.knoden.pim.apps;

import com.knoden.pim.events.ContextHandler;
import com.knoden.pim.events.PimModule;
import com.knoden.pim.events.messages.EventMessage;
import com.knoden.pim.events.module.ModuleDescriptor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LiveModuleDirectoryTest {

    @Test
    void describesTheHandlersSaveLabelAndCloseBehavior() {
        ContextHandler queue = new MinimalHandler() {
            @Override public String saveLabel() { return "SEND"; }
            @Override public boolean closeSkipsToNext() { return true; }
        };

        ModuleDescriptor descriptor = new LiveModuleDirectory(List.of(module("mail", queue))).all().get(0);

        assertEquals("SEND", descriptor.saveLabel());
        assertTrue(descriptor.closeSkipsToNext());
    }

    @Test
    void aHandlerThatDeclaresNeitherGetsTheDefaults() {
        ModuleDescriptor descriptor = new LiveModuleDirectory(List.of(module("notes", new MinimalHandler())))
                .all().get(0);

        assertEquals("SAVE", descriptor.saveLabel());
        assertFalse(descriptor.closeSkipsToNext());
    }

    @Test
    void leavesOutAModuleNotShownToTheProfileAsking() {
        ContextHandler adminsOnly = new MinimalHandler() {
            @Override public boolean shownToCurrentProfile() { return false; }
        };

        List<ModuleDescriptor> modules = new LiveModuleDirectory(
                List.of(module("notes", new MinimalHandler()), module("accounts", adminsOnly))).all();

        assertEquals(List.of("notes"), modules.stream().map(ModuleDescriptor::moduleId).toList());
    }

    @Test
    void findsOnlyAModuleShownToTheProfileAsking() {
        ContextHandler adminsOnly = new MinimalHandler() {
            @Override public boolean shownToCurrentProfile() { return false; }
        };
        LiveModuleDirectory directory = new LiveModuleDirectory(
                List.of(module("notes", new MinimalHandler()), module("accounts", adminsOnly)));

        assertTrue(directory.findShown("notes").isPresent());
        assertTrue(directory.findShown("accounts").isEmpty());
        assertTrue(directory.findShown("no-such-module").isEmpty());
    }

    @Test
    void listsAiFirstAndAdministrationAppsLast() {
        ContextHandler administration = new MinimalHandler() {
            @Override public boolean administration() { return true; }
        };

        List<ModuleDescriptor> modules = new LiveModuleDirectory(List.of(module("notes", new MinimalHandler()),
                module("accounts", administration), module("author", new MinimalHandler()),
                module("ai", new MinimalHandler()))).all();

        assertEquals(List.of("ai", "author", "notes", "accounts"),
                modules.stream().map(ModuleDescriptor::moduleId).toList());
        assertEquals(List.of(false, false, false, true),
                modules.stream().map(ModuleDescriptor::administration).toList());
    }

    @Test
    void anAppTheProfileMustSeeFirstIsListedAheadOfAi() {
        ContextHandler setup = new MinimalHandler() {
            @Override public boolean opensFirst() { return true; }
            @Override public boolean administration() { return true; }
        };

        List<ModuleDescriptor> modules = new LiveModuleDirectory(List.of(module("notes", new MinimalHandler()),
                module("setup", setup), module("ai", new MinimalHandler()))).all();

        assertEquals(List.of("setup", "ai", "notes"), modules.stream().map(ModuleDescriptor::moduleId).toList());
    }

    @Test
    void namesThePersonsEverydayAppsAsTheMenuDoes() {
        ContextHandler administration = new MinimalHandler() {
            @Override public boolean administration() { return true; }
        };
        ContextHandler hidden = new MinimalHandler() {
            @Override public boolean shownToCurrentProfile() { return false; }
        };
        ContextHandler rss = new MinimalHandler() {
            @Override public String navLabel() { return "RSS"; }
        };

        List<String> apps = new LiveModuleDirectory(List.of(module("notes", new MinimalHandler()),
                module("accounts", administration), module("ai", new MinimalHandler()), module("rss", rss),
                module("mail", hidden), module("calendar", new MinimalHandler()))).appsShown();

        assertEquals(List.of("Calendar", "Notes", "RSS"), apps);
    }

    private static PimModule module(String id, ContextHandler handler) {
        PimModule module = mock(PimModule.class);
        when(module.getModuleId()).thenReturn(id);
        when(module.getContextHandler()).thenReturn(handler);
        return module;
    }

    private static class MinimalHandler implements ContextHandler {
        @Override public String getPanelTitle() { return "TITLE"; }
        @Override public List<String> getOptions() { return List.of(); }
        @Override public EventMessage buildSaveMessage(String payload) { throw new UnsupportedOperationException(); }
    }
}
