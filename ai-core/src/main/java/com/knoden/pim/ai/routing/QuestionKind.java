package com.knoden.pim.ai.routing;

/**
 * What kind of question the user asked, which decides where its answer comes from (see
 * {@link QuestionSorter}). Measured 2026-10-27 on 154 hand-labeled questions: gemma4:latest sorted
 * 97% right, llama3.1:8b and mistral-nemo 96-97% once lasting and current facts were one kind
 * (their misses were mostly the line between the two, and both lead to the same sources).
 */
public enum QuestionKind {

    /** About the user themselves: their people, pets, appointments, notes, documents, money. */
    PERSONAL,
    /** Tells the assistant to do something: remember, schedule, remind, add, cancel. */
    ACTION,
    /** A fact about the world, lasting or current: places, people, history, news, weather, prices. */
    WORLD,
    /** A calculation, a unit conversion, a date or time. */
    MATH,
    /** Distance, travel time or directions between places, or the nearest place of a kind. */
    ROUTE,
    /** How to do something, advice, an explanation, writing, a plan or a comparison. */
    REASONING,
    /** Greetings, thanks, short replies, questions about the assistant. */
    CHAT;

    /** Whether the answer is out in the world, so it may be looked up outside PIM. */
    public boolean answeredFromTheWorld() {
        return this == WORLD || this == ROUTE;
    }

    /** Whether it's small talk, which needs no note about what the user saved. */
    public boolean smallTalk() {
        return this == CHAT;
    }

    /** Whether the answer may be worked out by a {@link Calculator} rather than the model's own arithmetic. */
    public boolean calculated() {
        return this == MATH;
    }

    /** Whether the answer needs the time now, here or elsewhere (see {@link WorldClock}). */
    public boolean readsTheClock() {
        return this == MATH;
    }
}
