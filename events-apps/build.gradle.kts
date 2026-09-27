// The app layer of the event bus, for editions with apps and a UI: context handlers and PimModule,
// module descriptors and menu options, form fields and form views, the output area's HTML helpers,
// the rich AppUiMessage replies (HTML, cards, views, forms, files), module directory / action relay /
// usage / color messages, local-only operator commands, and the codec that carries forms on the
// wire. Ported from upstream PIM's events module. The headless edition never depends on it.
plugins {
    `java-library`
}

dependencies {
    api(project(":events-core"))

    testImplementation("org.mockito:mockito-junit-jupiter")
}
