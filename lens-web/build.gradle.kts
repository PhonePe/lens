plugins {
    base
}

val bundle by tasks.registering(Sync::class) {
    from("src")
    into(layout.buildDirectory.dir("bundle"))
}

tasks.assemble {
    dependsOn(bundle)
}

configurations.create("webBundle") {
    isCanBeConsumed = true
    isCanBeResolved = false
    outgoing.artifact(bundle.map { it.destinationDir }) {
        builtBy(bundle)
    }
}
