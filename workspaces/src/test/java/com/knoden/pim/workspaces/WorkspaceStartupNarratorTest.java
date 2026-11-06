package com.knoden.pim.workspaces;

import com.knoden.pim.events.messages.ModuleColorMessage;
import com.knoden.pim.events.messages.UiMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.env.MockEnvironment;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class WorkspaceStartupNarratorTest {

    @Mock
    private ApplicationEventPublisher publisher;

    private final MockEnvironment environment = new MockEnvironment();

    private WorkspaceStartupNarrator narrator;

    private void givenLoadedDescriptors(PimiDescriptor... descriptors) {
        givenLoadResult(new WorkspaceLoadResult("home", List.of(descriptors), List.of()));
    }

    private void givenLoadResult(WorkspaceLoadResult result) {
        environment.getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource(
                WorkspaceClasspathEnvironmentPostProcessor.LOADED_PROPERTY_SOURCE,
                Map.of(WorkspaceClasspathEnvironmentPostProcessor.LOADED_KEY, result)));
        narrator = new WorkspaceStartupNarrator(publisher, environment);
    }

    private PimiDescriptor descriptor(String id, String color) {
        return new PimiDescriptor(id, id, "1.0.0", "", "", "", color, Path.of(id + ".pimi"), null, null);
    }

    @Test
    void onApplicationStarted_publishesOnlyPimisWithADeclaredColor() {
        givenLoadedDescriptors(descriptor("mail", "#abcdef"), descriptor("task", ""), descriptor("im", null));

        narrator.onApplicationStarted();

        ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
        verify(publisher, times(2)).publishEvent(events.capture());
        ModuleColorMessage colorMessage = events.getAllValues().stream()
                .filter(ModuleColorMessage.class::isInstance)
                .map(ModuleColorMessage.class::cast)
                .findFirst().orElseThrow();
        assertThat(colorMessage.colorsByModuleId()).containsExactly(Map.entry("mail", "#abcdef"));
    }

    @Test
    void onApplicationStarted_noDescriptorDeclaresAColor_publishesEmptyMap() {
        givenLoadedDescriptors(descriptor("task", ""), descriptor("im", null));

        narrator.onApplicationStarted();

        ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
        verify(publisher, times(2)).publishEvent(events.capture());
        ModuleColorMessage colorMessage = events.getAllValues().stream()
                .filter(ModuleColorMessage.class::isInstance)
                .map(ModuleColorMessage.class::cast)
                .findFirst().orElseThrow();
        assertThat(colorMessage.colorsByModuleId()).isEmpty();
    }

    // Before, the line named the file id ("just-my-diary"), not the name the user typed.
    @Test
    void onApplicationStarted_namesTheAppsLeftOutForTheWorkspaceLimit() {
        givenLoadResult(new WorkspaceLoadResult("home", "Home", List.of(descriptor("diary", "")), List.of(), List.of(),
                List.of(), List.of("rss", "im")));

        narrator.onApplicationStarted();

        ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
        verify(publisher, times(3)).publishEvent(events.capture());
        assertThat(events.getAllValues()).filteredOn(UiMessage.Activity.class::isInstance)
                .extracting(event -> ((UiMessage.Activity) event).text())
                .contains("Your \"Home\" workspace lists more apps than the 7 a workspace holds, so rss, im didn't open."
                        + " Remove apps from the workspace to choose which 7 open.");
    }

    @Test
    void onApplicationStarted_namesTheWorkspaceAsTheUserTypedIt() {
        givenLoadResult(new WorkspaceLoadResult("just-my-diary", "Just my diary", List.of(descriptor("diary", "")), List.of()));

        narrator.onApplicationStarted();

        ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
        verify(publisher, times(2)).publishEvent(events.capture());
        assertThat(events.getAllValues()).filteredOn(UiMessage.Activity.class::isInstance)
                .extracting(event -> ((UiMessage.Activity) event).text())
                .containsExactly("Loaded your diary app in your \"Just my diary\" workspace.");
    }

    @Test
    void onApplicationStarted_refusedPimis_areNarratedWithoutAColorMessage() {
        givenLoadResult(new WorkspaceLoadResult("home", List.of(), List.of("mail", "task")));

        narrator.onApplicationStarted();

        ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
        verify(publisher, times(1)).publishEvent(events.capture());
        assertThat(events.getValue()).isInstanceOfSatisfying(UiMessage.Activity.class, activity ->
                assertThat(activity.text()).contains("mail, task").contains("trusted list"));
    }

    @Test
    void onApplicationStarted_aPimiThatDoesntRunHere_isNarratedWithItsReason() {
        givenLoadResult(new WorkspaceLoadResult("home", "Home", List.of(), List.of(), List.of(
                new WorkspaceLoadResult.IncompatiblePimi("notes", "Notes", "2.0.0", "it needs a newer PIM"))));

        narrator.onApplicationStarted();

        ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
        verify(publisher, times(1)).publishEvent(events.capture());
        assertThat(events.getValue()).isInstanceOfSatisfying(UiMessage.Activity.class, activity ->
                assertThat(activity.text()).isEqualTo("Didn't load Notes 2.0.0: it needs a newer PIM."));
    }

    @Test
    void onApplicationStarted_noLoadResult_publishesNothing() {
        narrator = new WorkspaceStartupNarrator(publisher, environment);

        narrator.onApplicationStarted();

        verify(publisher, times(0)).publishEvent(org.mockito.ArgumentMatchers.any(ModuleColorMessage.class));
        verify(publisher, times(0)).publishEvent(org.mockito.ArgumentMatchers.any(UiMessage.Activity.class));
    }
}
