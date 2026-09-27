package com.knoden.pim.profile;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class ProfileContextPropagatingTaskDecoratorTest {

    private final ProfileContextPropagatingTaskDecorator decorator = new ProfileContextPropagatingTaskDecorator();

    @AfterEach
    void tearDown() {
        ProfileContext.clear();
    }

    @Test
    void carriesTheSubmittersProfileOntoAnotherThread() throws InterruptedException {
        ProfileContext.set("alice");
        AtomicReference<String> seen = new AtomicReference<>();
        Runnable task = decorator.decorate(() -> seen.set(ProfileContext.get()));

        Thread worker = new Thread(task);
        worker.start();
        worker.join();

        assertThat(seen.get()).isEqualTo("alice");
    }

    @Test
    void runningOnTheSubmittingThreadKeepsItsProfileAfterwards() {
        ProfileContext.set("alice");
        Runnable task = decorator.decorate(() -> { });

        task.run();

        assertThat(ProfileContext.get()).isEqualTo("alice");
    }

    @Test
    void aReusedThreadNeverKeepsAnotherTasksProfile() {
        ProfileContext.set("alice");
        Runnable alicesTask = decorator.decorate(() -> { });
        ProfileContext.clear();
        AtomicReference<String> seenByUnauthenticatedTask = new AtomicReference<>("unset");
        Runnable unauthenticatedTask = decorator.decorate(() -> seenByUnauthenticatedTask.set(ProfileContext.get()));

        alicesTask.run();
        unauthenticatedTask.run();

        assertThat(ProfileContext.get()).isNull();
        assertThat(seenByUnauthenticatedTask.get()).isNull();
    }
}
