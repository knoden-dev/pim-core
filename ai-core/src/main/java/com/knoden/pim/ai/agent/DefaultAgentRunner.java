package com.knoden.pim.ai.agent;

import com.knoden.pim.ai.agent.AgentRun.Stop;
import com.knoden.pim.ai.agent.AgentRun.ToolStep;
import com.knoden.pim.ai.tools.ToolKind;
import com.knoden.pim.profile.CurrentProfile;
import com.knoden.pim.profile.ProfileContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.DefaultToolCallingManager;
import org.springframework.ai.model.tool.ToolCallLimitBehavior;
import org.springframework.ai.model.tool.ToolCallLimitExceededException;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * Runs an agent through Spring AI's own tool loop: the chat client's {@link ToolCallingAdvisor},
 * with Spring's tool-call limit and PIM's {@link ApprovingToolCallingManager} around it. Each
 * stretch of a run works on its own virtual thread, with the caller's profile binding, so the
 * agent's timeout holds even when the model hangs.
 */
@Service
public class DefaultAgentRunner extends BaseAgentRunner {

    private static final Logger log = LoggerFactory.getLogger(DefaultAgentRunner.class);

    public DefaultAgentRunner(ChatModel chatModel, CurrentProfile currentProfile) {
        super(chatModel, currentProfile);
    }

    @Override
    public AgentRun run(Agent agent, String task, AgentListener listener) {
        String profileId = requireProfile();
        ApprovingToolCallingManager manager = manager(agent, Set.of(), Set.of(), listener, false);
        return stretch(agent, profileId, manager, List.of(), false, Set.of(), Set.of(), Duration.ZERO,
                chat -> chat.prompt().system(agent.instructions()).user(task));
    }

    @Override
    public AgentRun resume(AgentRun paused, Approval approval, AgentListener listener) {
        if (paused.stop() != Stop.NEEDS_APPROVAL) throw new IllegalStateException("This run doesn't wait for approval");
        String profileId = requireProfile();
        if (!profileId.equals(paused.profileId()))
            throw new IllegalStateException("Only the profile that started a run may resume it");

        Agent agent = paused.agent();
        ApprovalNeeded waiting = paused.paused();
        Set<ToolCall> approved = new HashSet<>(paused.approved());
        Set<ToolCall> declined = new HashSet<>(paused.declined());
        (approval.approved() ? approved : declined).addAll(waiting.waiting());
        // Whether the run read someone else's text before it paused: its steps say which tools ran.
        boolean othersRead = paused.steps().stream()
                .anyMatch(step -> step.ran() && agent.kindOf(step.tool()).map(ToolKind::readsOthers).orElse(false));
        ApprovingToolCallingManager manager = manager(agent, approved, declined, listener, othersRead);

        // First the round the run stopped at, now decided; then Spring's loop goes on from there.
        return stretch(agent, profileId, manager, paused.steps(), true, approved, declined, paused.took(), chat -> {
            ToolCallingChatOptions options = ToolCallingChatOptions.builder().toolCallbacks(agent.toolCallbacks()).build();
            List<Message> history = manager.executeToolCalls(new Prompt(waiting.historyBefore(), options),
                            ChatResponse.builder().generations(List.of(new Generation(waiting.asked()))).build())
                    .conversationHistory();
            return chat.prompt().messages(history);
        });
    }

    private ApprovingToolCallingManager manager(Agent agent, Set<ToolCall> approved, Set<ToolCall> declined,
                                                AgentListener listener, boolean othersRead) {
        ToolCallingManager limited = DefaultToolCallingManager.builder()
                .maxTotalToolCalls(agent.maxToolCalls())
                .onLimitExceeded(ToolCallLimitBehavior.THROW)
                .build();
        return new ApprovingToolCallingManager(limited, agent.freeToUse(), approved, declined, listener,
                agent::kindOf, othersRead);
    }

    private AgentRun stretch(Agent agent, String profileId, ApprovingToolCallingManager manager,
                             List<ToolStep> stepsBefore, boolean approvalAsked,
                             Set<ToolCall> approved, Set<ToolCall> declined, Duration tookBefore,
                             Function<ChatClient, ChatClient.ChatClientRequestSpec> request) {
        ChatClient chat = ChatClient.builder(chatModel).build();
        // The run's thread gets exactly what the caller's had: a bound profile means a remote
        // request (ProfileContext.isRemote()), so binding one for a desktop run would make its
        // tools treat the user's own disk as a server's.
        String bound = ProfileContext.get();
        FutureTask<ChatResponse> work = new FutureTask<>(() -> {
            AtomicReference<ChatResponse> response = new AtomicReference<>();
            Runnable call = () -> response.set(request.apply(chat)
                    .tools((Object[]) agent.toolCallbacks())
                    .advisors(ToolCallingAdvisor.builder().toolCallingManager(manager).build())
                    .call().chatResponse());
            if (bound != null) ProfileContext.runAs(bound, call);
            else call.run();
            return response.get();
        });
        long started = System.nanoTime();
        Thread.ofVirtual().name("agent-" + agent.id()).start(work);

        Stop stop;
        String answer = "";
        ApprovalNeeded pausedAt = null;
        try {
            ChatResponse response = work.get(agent.timeout().toMillis(), TimeUnit.MILLISECONDS);
            Generation result = response == null ? null : response.getResult();
            String finish = result == null ? null : result.getMetadata().getFinishReason();
            String text = result == null ? null : result.getOutput().getText();
            if (ToolCallLimitExceededException.FINISH_REASON.equals(finish)) {
                stop = Stop.STEP_LIMIT;
            } else if (text == null || text.isBlank()) {
                stop = Stop.NOT_ANSWERED;
            } else {
                stop = Stop.ANSWERED;
                answer = text.strip();
            }
        } catch (TimeoutException e) {
            work.cancel(true);
            stop = Stop.TIMEOUT;
        } catch (ExecutionException e) {
            if (e.getCause() instanceof ApprovalNeeded needed) {
                stop = Stop.NEEDS_APPROVAL;
                pausedAt = needed;
                approvalAsked = true;
            } else if (e.getCause() instanceof ToolCallLimitExceededException) {
                // The round decided on resume runs before Spring's loop, which would catch this itself.
                stop = Stop.STEP_LIMIT;
            } else {
                stop = Stop.MODEL_UNAVAILABLE;
                log.warn("Agent {} stopped: the model call failed ({})", agent.id(), e.getCause().getMessage());
                log.debug("Agent {} failure", agent.id(), e.getCause());
            }
        } catch (InterruptedException e) {
            work.cancel(true);
            Thread.currentThread().interrupt();
            stop = Stop.MODEL_UNAVAILABLE;
        }

        List<ToolStep> steps = new ArrayList<>(stepsBefore);
        steps.addAll(manager.steps());
        Duration took = tookBefore.plusNanos(System.nanoTime() - started);
        log.debug("Agent {} for {}: {} after {} tool calls in {} ms", agent.id(), profileId, stop, steps.size(), took.toMillis());
        return new AgentRun(agent, profileId, stop, answer, steps, took, approvalAsked, pausedAt, approved, declined);
    }
}
