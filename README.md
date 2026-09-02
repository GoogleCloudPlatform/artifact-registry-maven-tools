# Artifact Registry Maven Tools

This repository contains tools to help with interacting with Maven repositories hosted on Artifact Registry.

## Authentication

Requests to Artifact Registry will be authenticated using credentials from the environment. The
tools described below search the environment for credentials in the following order:
1. [Google Application Default Credentials](https://developers.google.com/accounts/docs/application-default-credentials).
    * Note: It is possible to set Application Default Credentials for a user account via `gcloud auth login --update-adc` or `gcloud auth application-default login`
1. From the `gcloud` SDK. (i.e., the access token printed via `gcloud config config-helper --format='value(credential.access_token)'`)
    * Hint: You can see which account is active with the command `gcloud config config-helper --format='value(configuration.properties.core.account)'`

## Maven Setup

The Artifact Registry Wagon is an implementation of the
[Maven Wagon API](https://maven.apache.org/wagon/) which allows you to configure Maven to interact
with repositories stored in Artifact Registry.

To enable the wagon, add the following configuration to the `pom.xml` in your project root:

```xml
    <extensions>
        <extension>
            <groupId>com.google.cloud.artifactregistry</groupId>
            <artifactId>artifactregistry-maven-wagon</artifactId>
            <version>2.2.5</version>
        </extension>
    </extensions>
```

You can then configure repositories by using the "artifactregistry://" prefix.
In this example the repository is in 'us-west1', you should use the correct
location for your repository.

```xml
  <repositories>
    <repository>
      <id>my-repository</id>
      <url>artifactregistry://us-west1-maven.pkg.dev/PROJECT_ID/REPOSITORY_ID</url>
      <releases>
        <enabled>true</enabled>
        <updatePolicy>always</updatePolicy>
      </releases>
      <snapshots>
        <enabled>true</enabled>
      </snapshots>
    </repository>
  </repositories>
```

Where
* **PROJECT_ID** is the ID of the project.
* **REPOSITORY_ID** is the ID of the repository.

### Parent Pom Usage

To use a parent pom definition hosted at an Artifact Registry repository, some extra configuration is needed.
These can be found
at [Authenticating with a credential helper, step 6](https://cloud.google.com/artifact-registry/docs/java/authentication#auth-helper)

### Using a Corporate/HTTP(S) Proxy

The wagon honors the `<proxies>` configured in your Maven `settings.xml`. However, Maven selects
which proxy applies to a repository by matching the `<protocol>` of the `<proxy>` entry against the
literal URL scheme of the repository. Since Artifact Registry repositories use the custom
`artifactregistry://` scheme (even though the wagon always talks HTTPS under the hood), a proxy
declared only with `<protocol>https</protocol>` will **not** be applied to `artifactregistry://`
repositories, and requests will attempt a direct connection instead of going through the proxy.

To fix this, add a second `<proxy>` entry with `<protocol>artifactregistry</protocol>` pointing at
the same proxy:

```xml
<proxies>
  <proxy>
    <id>https_proxy</id>
    <active>true</active>
    <protocol>https</protocol>
    <host>proxy.example.com</host>
    <port>8080</port>
    <username>proxy-user</username>
    <password>proxy-password</password>
  </proxy>
  <proxy>
    <id>artifactregistry_proxy</id>
    <active>true</active>
    <protocol>artifactregistry</protocol>
    <host>proxy.example.com</host>
    <port>8080</port>
    <username>proxy-user</username>
    <password>proxy-password</password>
  </proxy>
</proxies>
```

Both entries can point at the same host/port/credentials; the second one only exists so Maven
attaches proxy information to the `artifactregistry://` repositories as well.

## Gradle Setup

To use Artifact Registry repositories with gradle, add the following configuration to the
`build.gradle` file in your project. In this example the repository is in 'us-west1',
you should use the correct location for your repository.

```gradle
plugins {
  id "com.google.cloud.artifactregistry.gradle-plugin" version "2.2.5"
}

repositories {
    maven {
      url 'artifactregistry://us-west1-maven.pkg.dev/PROJECT_ID/REPOSITORY_ID'
    }
}

publishing {
    repositories {
        maven {
          url 'artifactregistry://us-west1-maven.pkg.dev/PROJECT_ID/REPOSITORY_ID'
        }
    }
}
```

Where
* **PROJECT_ID** is the ID of the project.
* **REPOSITORY_ID** is the ID of the repository.

### Using the Dependency Resolution Management block in settings.gradle

The incubating but well supported [`dependenciesResolutionManagement` block](https://docs.gradle.org/current/userguide/centralizing_repositories.html) provides
a way to declare dependency repositories in a single project-wide location, within the `settings.gradle` file.

```gradle
plugins {
  id "com.google.cloud.artifactregistry.gradle-plugin" version "2.2.5"
}

dependencyResolutionManagement {
    repositories {
        maven {
            url 'artifactregistry://us-west1-maven.pkg.dev/PROJECT_ID/REPOSITORY_ID'
        }
    }
}
```

For `settings.gradle.kts` (Kotlin script) files:
```kotlin
plugins {
  id("com.google.cloud.artifactregistry.gradle-plugin").version("2.2.5")
}

dependencyResolutionManagement {
    repositories {
        maven {
            url = uri("artifactregistry://us-west1-maven.pkg.dev/PROJECT_ID/REPOSITORY_ID")
        }
    }
}
```

### Alternatives

If you need to use Artifact Registry repositories inside your `init.gradle` or `settings.gradle`, the plugin can also be used inside `init.gradle` or `settings.gradle` files.

* To use plugin inside `init.gradle` file:

```gradle
initscript {
  repositories {
    maven {
      url "https://plugins.gradle.org/m2/"
    }
  }
  dependencies {
    classpath "gradle.plugin.com.google.cloud.artifactregistry:artifactregistry-gradle-plugin:2.2.5"
  }
}

apply plugin: com.google.cloud.artifactregistry.gradle.plugin.ArtifactRegistryGradlePlugin
```

* To use plugin inside `settings.gradle` file:

```gradle
buildscript {
  repositories {
    maven {
      url "https://plugins.gradle.org/m2/"
    }
  }
  dependencies {
    classpath "gradle.plugin.com.google.cloud.artifactregistry:artifactregistry-gradle-plugin:2.2.5"
  }
}

apply plugin: "com.google.cloud.artifactregistry.gradle-plugin"
```
