// The messages that cross the client/server boundary (STOMP and REST) and their JSON codec - and
// nothing else, so a client can depend on the wire contract without the server's AI stack.
// events-core re-exports this module; the desktop client (client-api) depends on it alone.
plugins {
    `java-library`
}

dependencies {
    api("tools.jackson.core:jackson-databind")
}
