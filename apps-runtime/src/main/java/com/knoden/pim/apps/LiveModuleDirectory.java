package com.knoden.pim.apps;

import com.knoden.pim.events.AppDirectory;
import com.knoden.pim.events.ContextHandler;
import com.knoden.pim.events.form.FormField;
import com.knoden.pim.events.PimModule;
import com.knoden.pim.events.messages.EventMessage;
import com.knoden.pim.events.module.MenuOption;
import com.knoden.pim.events.module.ModuleDescriptor;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Live counterpart to {@code ModuleRegistry} (pim-ui)'s static, hand-maintained mirror - built directly
 * from whatever real {@link PimModule} beans exist in this process's own Spring context, rather
 * than a client-safe copy of their {@link ContextHandler}s. Only meaningful where those beans
 * actually exist: the full desktop app, once {@code WorkspaceClasspathEnvironmentPostProcessor}
 * has put every loaded pimi's classes on the classpath before component scanning runs. Under the
 * thin remote client ({@code client-launcher}), no business-module beans are ever present - Spring
 * still injects the (empty) {@code List<PimModule>} without error, so {@link #hasAny()} is simply
 * {@code false} there, no {@code @ConditionalOnProperty} needed to tell the two cases apart.
 * <p>
 * {@code ContextHandler.getOptions()} carries plain option labels; a label only gets a non-null
 * {@link MenuOption} command if the handler's {@code getOptionCommands()} maps it to one (e.g.
 * Calendar's "View Day" -&gt; "/show day") - otherwise a click still submits the label as typed
 * free text, {@link MenuOption}'s documented behavior for a {@code null} command. A pimi module
 * whose static {@code ModuleRegistry} (pim-ui) entry wires a literal command (e.g. Mail's
 * `/stats`/`/save`/etc. quick-actions) that it hasn't also exposed via {@code getOptionCommands()}
 * still works typed manually, it just doesn't auto-fill from this directory.
 */
@Component
public class LiveModuleDirectory implements AppDirectory {

    /** "ai" always sorts first (the nav bar's far-left slot - see ModernHudView's index-0-selected
     * default), then the everyday apps alphabetically, then the administration apps
     * ({@link ContextHandler#administration()}) alphabetically - the same "ai" first as
     * {@code ModuleRegistry} (pim-ui)'s own {@code NAV_ORDER}, kept in sync by hand since it's one line in
     * each of two otherwise-unrelated classes. Plain PimModule beans have no natural order of
     * their own (Spring's injection order isn't a promise), so without this all() would silently
     * hash-order the nav bar and, worse, pick a non-"ai" context as the default-selected one. */
    private static final Comparator<PimModule> NAV_ORDER =
            Comparator.comparing((PimModule module) -> !"ai".equals(module.getModuleId()))
                    .thenComparing(module -> module.getContextHandler().administration())
                    .thenComparing(PimModule::getModuleId);

    private final Map<String, PimModule> modulesById;

    public LiveModuleDirectory(List<PimModule> modules) {
        this.modulesById = modules.stream()
                .sorted(NAV_ORDER)
                .collect(Collectors.toMap(PimModule::getModuleId, Function.identity(), (a, b) -> a,
                        LinkedHashMap::new));
    }

    public boolean hasAny() {
        return !modulesById.isEmpty();
    }

    /** The modules shown to the profile bound to this thread ({@link ContextHandler#shownToCurrentProfile}),
     * any it must see first ({@link ContextHandler#opensFirst}) ahead of the rest. */
    public List<ModuleDescriptor> all() {
        return modulesById.values().stream()
                .filter(module -> module.getContextHandler().shownToCurrentProfile())
                .sorted(Comparator.comparing((PimModule module) -> !module.getContextHandler().opensFirst()))
                .map(this::describe)
                .toList();
    }

    /** The everyday apps of {@link #all()}, named as the app menu names them (pim-ui's nav.js
     * navLabel: the handler's own label, else the module id capitalized). */
    @Override
    public List<String> appsShown() {
        return all().stream()
                .filter(module -> !"ai".equals(module.moduleId()) && !Boolean.TRUE.equals(module.administration()))
                .map(module -> module.navLabel().isEmpty()
                        ? module.moduleId().substring(0, 1).toUpperCase(Locale.ROOT) + module.moduleId().substring(1)
                        : module.navLabel())
                .toList();
    }

    /** The module's handler if it is shown to the profile bound to this thread, the same rule as
     * {@link #all()}. Use this for anything a client asked for: a client can name any module id,
     * including one it was never shown (an administration page). */
    public Optional<ClientContextHandler> findShown(String moduleId) {
        PimModule module = modulesById.get(moduleId);
        if (module == null || !module.getContextHandler().shownToCurrentProfile()) {
            return Optional.empty();
        }
        return Optional.of(adapt(module.getContextHandler(), describe(module)));
    }

    /** The module's handler whoever is asking: only for the local window, never for a client's
     * request (see {@link #findShown}). */
    public ClientContextHandler get(String moduleId) {
        PimModule module = modulesById.get(moduleId);
        if (module == null) {
            throw new IllegalArgumentException("No handler found for context: " + moduleId);
        }
        return adapt(module.getContextHandler(), describe(module));
    }

    private ModuleDescriptor describe(PimModule module) {
        ContextHandler handler = module.getContextHandler();
        Map<String, String> optionCommands = handler.getOptionCommands();
        Map<String, List<String>> optionSubmenus = handler.getOptionSubmenus();
        List<MenuOption> options = handler.getOptions().stream()
                .map(option -> {
                    List<MenuOption> children = optionSubmenus.getOrDefault(option, List.of()).stream()
                            .map(child -> new MenuOption(child, optionCommands.get(child)))
                            .toList();
                    return new MenuOption(option, optionCommands.get(option), children);
                })
                .toList();
        return new ModuleDescriptor(module.getModuleId(), handler.getPanelTitle(), options,
                handler.hasConversationManager(), handler.hasMarkdownRenderer(),
                handler.hasStructuredForm(), handler.getFormFields(), handler.autoSaveOnAppExit(),
                handler.keepsConversationOnSave(), handler.onOpenCommand(),
                handler.saveLabel(), handler.closeSkipsToNext(), handler.navLabel(), handler.administration());
    }

    private ClientContextHandler adapt(ContextHandler handler, ModuleDescriptor descriptor) {
        return new ClientContextHandler() {
            @Override
            public ModuleDescriptor descriptor() {
                return descriptor;
            }

            @Override
            public EventMessage buildSaveMessage(String payload) {
                return handler.buildSaveMessage(payload);
            }

            @Override
            public EventMessage buildSaveMessage(UUID conversationId, String payload) {
                return handler.buildSaveMessage(conversationId, payload);
            }

            @Override
            public boolean hasStructuredForm() {
                return handler.hasStructuredForm();
            }

            @Override
            public List<FormField> getFormFields() {
                return handler.getFormFields();
            }

            @Override
            public EventMessage buildFormSaveMessage(Map<String, String> fieldValues) {
                return handler.buildFormSaveMessage(fieldValues);
            }

            @Override
            public EventMessage buildFormSubmitMessage(UUID conversationId, Map<String, String> fieldValues) {
                return handler.buildFormSubmitMessage(conversationId, fieldValues);
            }

            @Override
            public EventMessage buildSubmitMessage(UUID conversationId, String payload) {
                return handler.buildSubmitMessage(conversationId, payload);
            }

            @Override
            public EventMessage buildClearMessage(UUID conversationId) {
                return handler.buildClearMessage(conversationId);
            }

            @Override
            public EventMessage buildCloseMessage(UUID conversationId) {
                return handler.buildCloseMessage(conversationId);
            }

            @Override
            public boolean autoSaveOnAppExit() {
                return handler.autoSaveOnAppExit();
            }

            @Override
            public boolean keepsConversationOnSave() {
                return handler.keepsConversationOnSave();
            }
        };
    }
}
