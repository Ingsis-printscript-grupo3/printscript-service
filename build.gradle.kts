import io.gitlab.arturbosch.detekt.getSupportedKotlinVersion

plugins {
    kotlin("jvm") version "2.3.21"
    kotlin("plugin.spring") version "2.3.21"
    id("org.springframework.boot") version "4.1.1"
    id("io.spring.dependency-management") version "1.1.7"
    id("org.jlleitschuh.gradle.ktlint") version "12.1.1"
    id("io.gitlab.arturbosch.detekt") version "1.23.7"
    jacoco
}

group = "org.printscript"
version = "0.0.1-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
    maven {
        name = "GitHubPackages"
        url = uri("https://maven.pkg.github.com/Ingsis-printscript-grupo3/printscript")
        credentials {
            username = (findProperty("github.user") as String?) ?: System.getenv("GITHUB_ACTOR")
            password = (findProperty("github.token") as String?) ?: System.getenv("GITHUB_TOKEN")
        }
    }
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-data-redis")
    // GET /actuator/health: lo usa el compose para saber si el servicio esta arriba
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    implementation("tools.jackson.module:jackson-module-kotlin")
    // la API del agente de New Relic, para que la traza cruce Redis (ADR-015). Sin el agente, en local y en los
    // tests, sus metodos no hacen nada. Misma version que el agente de la imagen (NEW_RELIC_AGENT_VERSION)
    implementation("com.newrelic.agent.java:newrelic-api:9.5.0")
    implementation("org.printscript:runner:1.1.0")
    // el runner no los expone con api, y el servicio arma su propio linter y formatter
    implementation("org.printscript:linter:1.1.0")
    implementation("org.printscript:formatter:1.1.0")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
    // los tests de RedisStreamRunner corren contra un Redis de verdad en un contenedor: ack, reclamo, DLQ y
    // NOGROUP son comportamiento de Redis, y un fake solo probaria lo que el fake cree que hace Redis
    testImplementation("org.testcontainers:testcontainers")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll("-Xjsr305=strict", "-Xannotation-default-target=param-property")
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
    // el perfil test apaga el worker de Redis en todos los tests (P2 de la auditoria de calidad): sin esto, las clases
    // sin @ActiveProfiles("test") arrancaban un consumidor contra localhost:6379, y con el compose levantado le
    // robaban mensajes. El runner tiene su propio test contra un Redis en contenedor
    systemProperty("spring.profiles.active", "test")
}

// cada corrida de los tests deja el reporte de coverage en build/reports/jacoco/test/html/index.html
tasks.test {
    finalizedBy(tasks.jacocoTestReport)
}

tasks.jacocoTestReport {
    dependsOn(tasks.test)
    reports {
        html.required = true
    }
}

// check falla si las lineas, los metodos o las ramas cubiertas bajan del 80%. Lineas y metodos son los que pide
// la catedra; ramas, porque es el contador que dice si se probaron los dos caminos de cada if. Van como limites
// separados: un solo numero (el default mide instrucciones) podria tapar a uno por debajo
tasks.jacocoTestCoverageVerification {
    dependsOn(tasks.test)
    violationRules {
        rule {
            limit {
                counter = "LINE"
                minimum = "0.80".toBigDecimal()
            }
            limit {
                counter = "METHOD"
                minimum = "0.80".toBigDecimal()
            }
            limit {
                counter = "BRANCH"
                minimum = "0.80".toBigDecimal()
            }
        }
    }
}

tasks.check {
    dependsOn(tasks.jacocoTestCoverageVerification)
}

// el plugin usa ktlint 1.0.1 por defecto, que no soporta Kotlin 2.3
ktlint {
    version.set("1.7.1")
}

detekt {
    config.setFrom("$rootDir/config/detekt/detekt.yml")
    buildUponDefaultConfig = true
}

// spring le impone su version de Kotlin a detekt
configurations.matching { it.name == "detekt" }.all {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.jetbrains.kotlin") {
            useVersion(getSupportedKotlinVersion())
        }
    }
}
