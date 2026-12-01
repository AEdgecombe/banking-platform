import jetbrains.buildServer.configs.kotlin.*
import jetbrains.buildServer.configs.kotlin.buildSteps.maven
import jetbrains.buildServer.configs.kotlin.buildSteps.script
import jetbrains.buildServer.configs.kotlin.triggers.schedule
import jetbrains.buildServer.configs.kotlin.triggers.vcs
import jetbrains.buildServer.configs.kotlin.vcs.GitVcsRoot

/*
 * Pipeline as code. In TeamCity: Project Settings > Versioned Settings > Synchronisation
 * enabled, settings format Kotlin, "use settings from VCS".
 *
 * Week 3-4: one build. Week 8 adds image push, terraform plan, approval and apply.
 */

version = "2025.07"

project {
    vcsRoot(BankingPlatformRepo)
    buildType(BuildAndTest)
    buildType(SecurityScan)
}

object BankingPlatformRepo : GitVcsRoot({
    name = "banking-platform"
    url = "https://github.com/AEdgecombe/banking-platform.git"
    branch = "refs/heads/main"
    branchSpec = "+:refs/heads/*"
})

object BuildAndTest : BuildType({
    name = "Build and test"
    description = "mvn clean verify: unit tests, then Testcontainers integration tests"

    vcs {
        root(BankingPlatformRepo)
    }

    steps {
        maven {
            name = "mvn clean verify"
            goals = "clean verify"
            runnerArgs = "-B -ntp"
            // Runs on the agent itself (its image ships JDK 21), not in a dockerImage: the
            // agent is a container, and the Docker wrapper would mount agent paths that do
            // not exist on the host. Testcontainers uses the agent's Docker socket instead.
        }
    }

    // Surefire and Failsafe reports are picked up automatically by the Maven runner.
    artifactRules = """
        user-service/target/user-service.jar
        account-service/target/account-service.jar
        transaction-service/target/transaction-service.jar
        notification-service/target/notification-service.jar
        cli/target/banking-cli.jar
    """.trimIndent()

    triggers {
        vcs {
            branchFilter = "+:*"
        }
    }
})

/*
 * Secret scan of the whole git history (gitleaks) and known-vulnerable dependencies (OWASP
 * Dependency-Check). Nightly on main and on demand, not per push: the vulnerability database
 * download is slow. Dependency-Check needs a free NVD API key in the password parameter
 * env.NVD_API_KEY; without it that step fails with a message saying so.
 */
object SecurityScan : BuildType({
    name = "Security scan"

    vcs {
        root(BankingPlatformRepo)
    }

    steps {
        script {
            name = "gitleaks (secrets in git history)"
            scriptContent = """
                set -eu
                version=8.30.1
                sha=551f6fc83ea457d62a0d98237cbad105af8d557003051f41f3e7ca7b3f2470eb
                dir="%system.teamcity.build.tempDir%/gitleaks"
                mkdir -p "${'$'}dir"
                curl -sSfL -o "${'$'}dir/gitleaks.tgz" \
                  "https://github.com/gitleaks/gitleaks/releases/download/v${'$'}{version}/gitleaks_${'$'}{version}_linux_x64.tar.gz"
                echo "${'$'}sha  ${'$'}dir/gitleaks.tgz" | sha256sum -c -
                tar -xzf "${'$'}dir/gitleaks.tgz" -C "${'$'}dir" gitleaks
                "${'$'}dir/gitleaks" git --redact --no-banner --config .gitleaks.toml .
            """.trimIndent()
        }
        script {
            name = "Check NVD API key"
            scriptContent = """
                if [ -z "${'$'}{NVD_API_KEY:-}" ]; then
                  echo "##teamcity[buildProblem description='NVD_API_KEY is not set. Get a free key at https://nvd.nist.gov/developers/request-an-api-key and add it as the password parameter env.NVD_API_KEY.']"
                  exit 1
                fi
            """.trimIndent()
        }
        maven {
            name = "OWASP Dependency-Check"
            goals = "verify"
            runnerArgs = "-B -ntp -Psecurity-scan -DskipTests"
        }
    }

    artifactRules = """
        target/dependency-check-report.html
        target/dependency-check-report.json
    """.trimIndent()

    triggers {
        schedule {
            schedulingPolicy = daily {
                hour = 2
            }
            branchFilter = "+:main"
            triggerBuild = always()
            withPendingChangesOnly = false
        }
    }
})
