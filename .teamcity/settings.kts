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
 * One build per module from a shared template, each triggered only by its own files (plus the
 * shared module and the root pom), so a change to one service doesn't rebuild the others. A
 * full build of main runs nightly as a safety net. Terraform is checked on every change to
 * infra/. Week 8 adds images, terraform plan and deploy.
 */

version = "2025.07"

val modules = listOf(
    ModuleBuild("user-service"),
    ModuleBuild("account-service"),
    ModuleBuild("transaction-service"),
    ModuleBuild("notification-service"),
    ModuleBuild("cli", jar = "banking-cli", usesCommon = false),
)

project {
    vcsRoot(BankingPlatformRepo)
    template(ModuleBuildTemplate)
    modules.forEach { buildType(it) }
    buildType(BuildAndTest)
    buildType(SecurityScan)
    buildType(InfraCheck)
}

object BankingPlatformRepo : GitVcsRoot({
    name = "banking-platform"
    url = "https://github.com/AEdgecombe/banking-platform.git"
    branch = "refs/heads/main"
    branchSpec = "+:refs/heads/*"
})

/** mvn verify for one module and what it depends on (-am), on the agent itself. */
object ModuleBuildTemplate : Template({
    name = "Module build"

    params {
        param("module", "")
    }

    vcs {
        root(BankingPlatformRepo)
    }

    steps {
        maven {
            name = "mvn verify %module%"
            goals = "clean verify"
            runnerArgs = "-B -ntp -pl %module% -am"
            // Runs on the agent itself (its image ships JDK 21), not in a dockerImage: the
            // agent is a container, and the Docker wrapper would mount agent paths that do
            // not exist on the host. Testcontainers uses the agent's Docker socket instead.
        }
    }
})

class ModuleBuild(module: String, jar: String = module, usesCommon: Boolean = true) : BuildType({
    id("Build_" + module.replace("-", "_"))
    name = "Build $module"
    templates(ModuleBuildTemplate)

    params {
        param("module", module)
    }

    artifactRules = "$module/target/$jar.jar"

    triggers {
        vcs {
            branchFilter = "+:*"
            // Trigger rules can't use parameters, so the paths are written out per module.
            triggerRules = listOfNotNull(
                "+:$module/**",
                "+:pom.xml",
                if (usesCommon) "+:platform-common/**" else null,
            ).joinToString("\n")
        }
    }
})

/** Everything at once: nightly on main and on demand, to catch what per-module triggers miss. */
object BuildAndTest : BuildType({
    name = "Full build (nightly)"
    description = "mvn clean verify for every module"

    vcs {
        root(BankingPlatformRepo)
    }

    steps {
        maven {
            name = "mvn clean verify"
            goals = "clean verify"
            runnerArgs = "-B -ntp"
        }
    }

    artifactRules = """
        user-service/target/user-service.jar
        account-service/target/account-service.jar
        transaction-service/target/transaction-service.jar
        notification-service/target/notification-service.jar
        cli/target/banking-cli.jar
    """.trimIndent()

    triggers {
        schedule {
            schedulingPolicy = daily {
                hour = 1
            }
            branchFilter = "+:main"
            triggerBuild = always()
            withPendingChangesOnly = false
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

/*
 * Terraform under infra/: formatting, validation of every root stack, and the module tests.
 * The tests run against mock AWS providers, so this build needs no AWS credentials and
 * creates nothing.
 */
object InfraCheck : BuildType({
    name = "Terraform check"

    vcs {
        root(BankingPlatformRepo)
    }

    steps {
        script {
            name = "fmt, validate, test"
            scriptContent = """
                set -eu
                version=1.17.2
                sha=e6f16b2f0b137ee5729caa8c4e79a3bae4ee261acd198a1fcfa8584a6296605b
                dir="%system.teamcity.build.tempDir%/terraform"
                mkdir -p "${'$'}dir"
                curl -sSfL -o "${'$'}dir/terraform.zip" \
                  "https://releases.hashicorp.com/terraform/${'$'}{version}/terraform_${'$'}{version}_linux_amd64.zip"
                echo "${'$'}sha  ${'$'}dir/terraform.zip" | sha256sum -c -
                unzip -oq "${'$'}dir/terraform.zip" terraform -d "${'$'}dir"
                export PATH="${'$'}dir:${'$'}PATH"
                cd infra
                ./check.sh
            """.trimIndent()
        }
    }

    triggers {
        vcs {
            branchFilter = "+:*"
            triggerRules = "+:infra/**"
        }
    }
})
