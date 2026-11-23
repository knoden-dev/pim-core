// Households (as in PIM): the rules for who may start, join, leave or be taken out of one, and what
// PIM tells people about it. Reached over the bus only (HouseholdMessage requests, from a page);
// checks against the HouseholdDirectory storage implements, then sends storage the change to apply.
// Depends on the kernel alone - no storage, no app layer - so any edition with more than one person
// can include it and the headless ones leave it out.
plugins {
    `java-library`
}

dependencies {
    api(project(":events-core"))
    implementation(project(":profile"))
    implementation("org.springframework.boot:spring-boot")
    implementation("org.springframework:spring-context")
    implementation("org.slf4j:slf4j-api")
    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")

    testImplementation("org.mockito:mockito-junit-jupiter")
}
