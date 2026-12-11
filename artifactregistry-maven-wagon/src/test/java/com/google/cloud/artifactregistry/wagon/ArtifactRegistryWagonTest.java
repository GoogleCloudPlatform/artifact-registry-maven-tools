/*
 * Copyright 2021 Google LLC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.google.cloud.artifactregistry.wagon;

import com.google.api.client.http.HttpHeaders;
import com.google.api.client.http.HttpResponseException;
import com.google.api.client.http.HttpStatusCodes;
import com.google.api.client.http.LowLevelHttpResponse;
import com.google.api.client.testing.http.MockHttpTransport;
import com.google.api.client.testing.http.MockLowLevelHttpRequest;
import com.google.api.client.testing.http.MockLowLevelHttpResponse;
import com.google.auth.Credentials;
import com.google.auth.oauth2.AccessToken;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.cloud.artifactregistry.auth.CommandExecutor;
import com.google.cloud.artifactregistry.auth.CredentialProvider;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.time.Instant;
import java.util.Date;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.maven.wagon.FileTestUtils;
import java.io.File;
import org.apache.maven.wagon.ResourceDoesNotExistException;
import org.apache.maven.wagon.authentication.AuthenticationException;
import org.apache.maven.wagon.authorization.AuthorizationException;
import org.apache.maven.wagon.repository.Repository;
import org.hamcrest.CoreMatchers;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExpectedException;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public class ArtifactRegistryWagonTest {

  @Rule
  public ExpectedException expectedException = ExpectedException.none();

  private final String REPO_URL = "artifactregistry://maven.pkg.dev/my-project/my-repo";

  @Test
  public void testAnonymousGet() throws Exception {
    MockHttpTransport transport = transportWithResponse("test content");
    ArtifactRegistryWagon wagon = new ArtifactRegistryWagon();
    wagon.setCredentialProvider(new FailingCredentialProvider(new IOException("failed to get access token")));
    wagon.setHttpTransportFactory(() -> transport);
    wagon.connect(new Repository("my-repo", REPO_URL));
    File f = FileTestUtils.createUniqueFile("my/artifact/dir", "test");
    wagon.get("my/resource", f);
    assertFileContains(f, "test content");
  }

  @Test
  public void testGetPermissionDenied() throws Exception {
    MockHttpTransport transport = failingTransportWithStatus(
        HttpStatusCodes.STATUS_CODE_UNAUTHORIZED);
    ArtifactRegistryWagon wagon = new ArtifactRegistryWagon();
    wagon.setCredentialProvider(new FailingCredentialProvider(new IOException("failed to get access token")));
    wagon.setHttpTransportFactory(() -> transport);
    wagon.connect(new Repository("my-repo", REPO_URL));
    File f = FileTestUtils.createUniqueFile("my/artifact/dir", "test");
    expectedException.expect(AuthorizationException.class);
    expectedException.expectMessage(CoreMatchers
        .containsString("Permission denied on remote repository (or it may not exist)"));
    expectedException.expectMessage(
        CoreMatchers.containsString("The request had no credentials"));
    wagon.get("my/resource", f);
  }

  @Test
  public void testNotFoundReturnsMessage() throws Exception {
    MockHttpTransport transport = failingTransportWithStatus(HttpStatusCodes.STATUS_CODE_NOT_FOUND);
    ArtifactRegistryWagon wagon = new ArtifactRegistryWagon();
    wagon.setCredentialProvider(new FailingCredentialProvider(new IOException("failed to get access token")));
    wagon.setHttpTransportFactory(() -> transport);
    wagon.connect(new Repository("my-repo", REPO_URL));
    File f = FileTestUtils.createUniqueFile("my/artifact/dir", "test");
    expectedException.expect(ResourceDoesNotExistException.class);
    expectedException.expectMessage(CoreMatchers.containsString("remote resource does not exist"));
    wagon.get("my/resource", f);
  }

  @Test
  public void testAuthenticatedGet() throws Exception {
    MockHttpTransport transport = new MockHttpTransport.Builder()
        .setLowLevelHttpResponse(new MockLowLevelHttpResponse().setContent("test content"))
        .build();
    ArtifactRegistryWagon wagon = new ArtifactRegistryWagon();
    wagon.setCredentialProvider((commandExecutor) -> GoogleCredentials.create(new AccessToken("test-access-token", Date.from(
        Instant.now().plusSeconds(1000)))));
    wagon.setHttpTransportFactory(() -> transport);
    wagon.connect(new Repository("my-repo", REPO_URL));
    File f = FileTestUtils.createUniqueFile("my/artifact/dir", "test");
    wagon.get("my/resource", f);
    assertFileContains(f, "test content");
    String authHeader = transport.getLowLevelHttpRequest().getFirstHeaderValue("Authorization");
    Assert.assertEquals("Bearer test-access-token", authHeader);
    Assert.assertEquals("https://maven.pkg.dev/my-project/my-repo/my/resource",
        transport.getLowLevelHttpRequest().getUrl());
  }

  @Test
  public void testAuthenticatedPut() throws Exception {
    MockHttpTransport transport = new MockHttpTransport.Builder()
        .setLowLevelHttpResponse(new MockLowLevelHttpResponse()).build();
    ArtifactRegistryWagon wagon = new ArtifactRegistryWagon();
    wagon.setCredentialProvider((commandExecutor) -> GoogleCredentials.create(new AccessToken("test-access-token", Date.from(
        Instant.now().plusSeconds(1000)))));
    wagon.setHttpTransportFactory(() -> transport);
    wagon.connect(new Repository("my-repo", REPO_URL));
    File f = FileTestUtils.createUniqueFile("my/artifact/dir", "test");
    //Files.asCharSink(f, Charset.defaultCharset()).write("test content");
    writeStringToFile(f, "test content");

    wagon.put(f, "my/resource");
    String authHeader = transport.getLowLevelHttpRequest().getFirstHeaderValue("Authorization");
    Assert.assertEquals("Bearer test-access-token", authHeader);
    Assert.assertEquals("test content", transport.getLowLevelHttpRequest().getContentAsString());
    Assert.assertEquals("https://maven.pkg.dev/my-project/my-repo/my/resource",
        transport.getLowLevelHttpRequest().getUrl());
  }

  @Test
  public void testPutPermissionDenied() throws Exception {
    MockHttpTransport transport = failingTransportWithStatus(
        HttpStatusCodes.STATUS_CODE_UNAUTHORIZED);
    ArtifactRegistryWagon wagon = new ArtifactRegistryWagon();
    wagon.setCredentialProvider(new FailingCredentialProvider(new IOException("failed to get access token")));
    wagon.setHttpTransportFactory(() -> transport);
    wagon.connect(new Repository("my-repo", REPO_URL));
    File f = FileTestUtils.createUniqueFile("my/artifact/dir", "test");
    writeStringToFile(f, "test content");
    //Files.asCharSink(f, Charset.defaultCharset()).write("test content");
    expectedException.expect(AuthorizationException.class);
    expectedException.expectMessage(CoreMatchers
        .containsString("Permission denied on remote repository (or it may not exist)"));
    expectedException.expectMessage(
        CoreMatchers.containsString("The request had no credentials"));
    wagon.put(f, "my/resource");
  }

  @Test
  public void testHeadPermissionDenied() throws Exception {
    MockHttpTransport transport = failingTransportWithStatus(
        HttpStatusCodes.STATUS_CODE_UNAUTHORIZED);
    ArtifactRegistryWagon wagon = new ArtifactRegistryWagon();
    wagon.setCredentialProvider(new FailingCredentialProvider(new IOException("failed to get access token")));
    wagon.setHttpTransportFactory(() -> transport);
    wagon.connect(new Repository("my-repo", REPO_URL));
    expectedException.expect(AuthorizationException.class);
    expectedException.expectMessage(CoreMatchers
        .containsString("Permission denied on remote repository (or it may not exist)"));
    wagon.resourceExists("my/resource");
  }

  @Test
  public void testHeadExists() throws Exception {
    MockHttpTransport transport = new MockHttpTransport.Builder()
        .setLowLevelHttpResponse(new MockLowLevelHttpResponse().setStatusCode(HttpStatusCodes.STATUS_CODE_OK))
        .build();
    ArtifactRegistryWagon wagon = new ArtifactRegistryWagon();
    wagon.setCredentialProvider((commandExecutor) -> GoogleCredentials.create(new AccessToken("test-access-token", Date.from(
        Instant.now().plusSeconds(1000)))));
    wagon.setHttpTransportFactory(() -> transport);
    wagon.connect(new Repository("my-repo", REPO_URL));
    Assert.assertTrue(wagon.resourceExists("my/resource"));
  }

  @Test
  public void testHeadNotFound() throws Exception {
    MockHttpTransport transport = failingTransportWithStatus(HttpStatusCodes.STATUS_CODE_NOT_FOUND);
    ArtifactRegistryWagon wagon = new ArtifactRegistryWagon();
    wagon.setCredentialProvider((commandExecutor) -> GoogleCredentials.create(new AccessToken("test-access-token", Date.from(
        Instant.now().plusSeconds(1000)))));
    wagon.setHttpTransportFactory(() -> transport);
    wagon.connect(new Repository("my-repo", REPO_URL));
    Assert.assertFalse(wagon.resourceExists("my/resource"));
  }

  @Test
  public void testRejectsNonArtifactRegistryAndBypassUrls() throws Exception {
    String[] rejectedUrls = {
      "artifactregistry://evil.test/attacker-repo",
      "artifactregistry://evilpkg.dev/my-project/my-repo",
      "artifactregistry://us-maven.pkg.dev.evil.com/my-project/my-repo",
      "artifactregistry://pkg.dev/my-project/my-repo",
      "artifactregistry://.pkg.dev/my-project/my-repo",
      "artifactregistry://a..pkg.dev/my-project/my-repo",
      "artifactregistry://us-maven.pkg.dev../my-project/my-repo",
      "artifactregistry://-us-maven.pkg.dev/my-project/my-repo",
      "artifactregistry://us-maven.pkg.dev:8443/my-project/my-repo",
      "artifactregistry://evil.com?.pkg.dev/repo",
      "artifactregistry://evil.com#.pkg.dev/repo",
      "artifactregistry://[evil.com:8443?.pkg.dev]/repo",
      "artifactregistry://[evil.com:8443#.pkg.dev]/repo",
      "artifactregistry://[us-maven.pkg.dev].evil.com/repo",
      "artifactregistry://x@[us-maven.pkg.dev]@evil.com/repo",
      "artifactregistry://evil.com@us-maven.pkg.dev/repo",
      "artifactregistry://us-maven.pkg.dev@evil.com/repo",
      "artifactregistry://@us-maven.pkg.dev/repo",
      "artifactregistry://:pass@us-maven.pkg.dev/repo",
      "artifactregistry:x.evil.io:@pkg.dev/repo",
      "artifactregistry:aa.e.co:x@a.pkg.dev/repo",
      "artifactregistry:us-maven.pkg.dev/repo",
      "artifactregistry:///us-maven.pkg.dev/repo",
      "artifactregistry://evil.com\\.pkg.dev/repo",
      "artifactregistry://evil.com%2f.pkg.dev/repo",
      "artifactregistry://us-maven.pkg.dev/repo?foo=bar",
      "artifactregistry://us-maven.pkg.dev/repo#frag",
      "artifactregistry://maven.pkg-tpczero.goog/proj/repo",
      "https://us-maven.pkg.dev/my-project/my-repo",
    };

    for (String rejectedUrl : rejectedUrls) {
      AtomicBoolean credentialRequested = new AtomicBoolean(false);
      AtomicBoolean transportCreated = new AtomicBoolean(false);
      ArtifactRegistryWagon wagon = new ArtifactRegistryWagon();
      wagon.setCredentialProvider(
          commandExecutor -> {
            credentialRequested.set(true);
            return GoogleCredentials.create(
                new AccessToken("test-access-token", Date.from(Instant.now().plusSeconds(1000))));
          });
      wagon.setHttpTransportFactory(
          () -> {
            transportCreated.set(true);
            return transportWithResponse("unexpected");
          });
      try {
        wagon.connect(new Repository("evil-repo", rejectedUrl));
        Assert.fail("Expected AuthenticationException for URL: " + rejectedUrl);
      } catch (AuthenticationException expected) {
        Assert.assertFalse(
            "Credentials should not be fetched for URL: " + rejectedUrl, credentialRequested.get());
        Assert.assertFalse(
            "Transport should not be created for URL: " + rejectedUrl, transportCreated.get());
      }
    }
  }

  @Test
  public void testAcceptsValidArtifactRegistryUrls() throws Exception {
    String[][] validCases = {
      {
        "artifactregistry://us-central1-maven.pkg.dev/my-project/my-repo",
        "https://us-central1-maven.pkg.dev/my-project/my-repo/my/resource"
      },
      {
        "artifactregistry://US-MAVEN.PKG.DEV/my-project/my-repo",
        "https://us-maven.pkg.dev/my-project/my-repo/my/resource"
      },
      {
        "ARTIFACTREGISTRY://Us-West1-Maven.Pkg.Dev/my-project/my-repo",
        "https://us-west1-maven.pkg.dev/my-project/my-repo/my/resource"
      },
      {
        "artifactregistry://us-maven.pkg.dev./my-project/my-repo",
        "https://us-maven.pkg.dev/my-project/my-repo/my/resource"
      },
      {
        "artifactregistry://us-maven.pkg.dev:443/my-project/my-repo",
        "https://us-maven.pkg.dev/my-project/my-repo/my/resource"
      },
      {
        "artifactregistry://us-maven.pkg.dev:0443/my-project/my-repo",
        "https://us-maven.pkg.dev/my-project/my-repo/my/resource"
      },
      {
        "artifactregistry://maven.us-central1.rep.pkg.dev/my-project/my-repo",
        "https://maven.us-central1.rep.pkg.dev/my-project/my-repo/my/resource"
      },
      {
        "artifactregistry://maven.us-central1.p.rep.pkg.dev/my-project/my-repo",
        "https://maven.us-central1.p.rep.pkg.dev/my-project/my-repo/my/resource"
      },
      {
        "artifactregistry://staging-qual-us-west1-maven.pkg.dev/my-project/my-repo",
        "https://staging-qual-us-west1-maven.pkg.dev/my-project/my-repo/my/resource"
      },
      {
        "artifactregistry://us-maven.pkg.dev/google.com:my-project/my-repo",
        "https://us-maven.pkg.dev/google.com:my-project/my-repo/my/resource"
      },
      {
        "artifactregistry://us-maven.pkg.dev",
        "https://us-maven.pkg.dev/my/resource"
      },
    };

    for (String[] validCase : validCases) {
      String repoUrl = validCase[0];
      String expectedRequestUrl = validCase[1];
      MockHttpTransport transport =
          new MockHttpTransport.Builder()
              .setLowLevelHttpResponse(new MockLowLevelHttpResponse().setContent("test content"))
              .build();
      ArtifactRegistryWagon wagon = new ArtifactRegistryWagon();
      wagon.setCredentialProvider(
          commandExecutor ->
              GoogleCredentials.create(
                  new AccessToken("test-access-token", Date.from(Instant.now().plusSeconds(1000)))));
      wagon.setHttpTransportFactory(() -> transport);
      wagon.connect(new Repository("my-repo", repoUrl));
      File f = FileTestUtils.createUniqueFile("my/artifact/dir", "test");
      wagon.get("my/resource", f);
      Assert.assertEquals(
          "Bearer test-access-token",
          transport.getLowLevelHttpRequest().getFirstHeaderValue("Authorization"));
      Assert.assertEquals(expectedRequestUrl, transport.getLowLevelHttpRequest().getUrl());
    }
  }

  @Test
  public void testRepositoryMutationAfterConnectDoesNotChangeTargetHost() throws Exception {
    MockHttpTransport transport =
        new MockHttpTransport.Builder()
            .setLowLevelHttpResponse(new MockLowLevelHttpResponse().setContent("test content"))
            .build();
    ArtifactRegistryWagon wagon = new ArtifactRegistryWagon();
    wagon.setCredentialProvider(
        commandExecutor ->
            GoogleCredentials.create(
                new AccessToken("test-access-token", Date.from(Instant.now().plusSeconds(1000)))));
    wagon.setHttpTransportFactory(() -> transport);
    Repository repo = new Repository("my-repo", REPO_URL);
    wagon.connect(repo);
    repo.setUrl("artifactregistry://evil.test/attacker-repo");
    File f = FileTestUtils.createUniqueFile("my/artifact/dir", "test");
    wagon.get("my/resource", f);
    Assert.assertEquals(
        "https://maven.pkg.dev/my-project/my-repo/my/resource",
        transport.getLowLevelHttpRequest().getUrl());
  }

  private void assertFileContains(File f, String wantContent) throws IOException {
    String content = readStringFromFile(f);

    //Files.asCharSource(f, Charset.defaultCharset()).read();
    Assert.assertEquals(wantContent, content);
  }

  private MockHttpTransport transportWithResponse(String content) {
    return new MockHttpTransport.Builder()
        .setLowLevelHttpResponse(new MockLowLevelHttpResponse().setContent(content))
        .build();
  }

  private MockHttpTransport failingTransport(IOException e) {
    return new MockHttpTransport.Builder().setLowLevelHttpRequest(new MockLowLevelHttpRequest() {
      @Override
      public LowLevelHttpResponse execute() throws IOException {
        throw e;
      }
    }).build();
  }

  private MockHttpTransport failingTransportWithStatus(int statusCode) {
    return failingTransport(
        new HttpResponseException.Builder(statusCode, "", new HttpHeaders()).build());
  }

  private static class FailingCredentialProvider implements CredentialProvider {
    private final IOException exception;

    public FailingCredentialProvider(IOException e) {
      this.exception = e;
    }

    @Override
    public Credentials getCredential(CommandExecutor commandExecutor) throws IOException {
      throw exception;
    }
  }

  private void writeStringToFile(File f, CharSequence content) throws IOException {
    FileWriter out = new FileWriter(f);
    out.append("test content");
    out.close();
  }

  private String readStringFromFile(File f) throws IOException {
    byte[] encoded = Files.readAllBytes(f.toPath());
    return new String(encoded, Charset.defaultCharset());
  }

}
