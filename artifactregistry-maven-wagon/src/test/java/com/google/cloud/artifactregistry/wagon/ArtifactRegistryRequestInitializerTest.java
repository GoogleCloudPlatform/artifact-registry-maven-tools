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

import com.google.api.client.http.GenericUrl;
import com.google.api.client.http.HttpRequest;
import com.google.api.client.http.HttpRequestFactory;
import com.google.api.client.http.HttpResponse;
import com.google.api.client.http.HttpResponseException;
import com.google.api.client.http.LowLevelHttpRequest;
import com.google.api.client.http.LowLevelHttpResponse;
import com.google.api.client.testing.http.MockHttpTransport;
import com.google.api.client.testing.http.MockLowLevelHttpRequest;
import com.google.api.client.testing.http.MockLowLevelHttpResponse;
import com.google.auth.Credentials;
import com.google.auth.oauth2.AccessToken;
import com.google.auth.oauth2.GoogleCredentials;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Assert;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;


@RunWith(JUnit4.class)
public class ArtifactRegistryRequestInitializerTest {

  @Test
  public void testInitialize() throws Exception {
    Credentials creds = GoogleCredentials.create(new AccessToken("test-access-token", Date.from(
        Instant.now().plusSeconds(1000))));
    ArtifactRegistryRequestInitializer initializer = new ArtifactRegistryRequestInitializer(creds, 100);
    MockHttpTransport transport = new MockHttpTransport.Builder()
        .setLowLevelHttpResponse(new MockLowLevelHttpResponse().setContent("test content"))
        .build();
    GenericUrl url = new GenericUrl("https://www.example.com");
    HttpRequestFactory requestFactory = transport.createRequestFactory(initializer);
    HttpRequest request = requestFactory.buildHeadRequest(url);
    Assert.assertEquals(request.getReadTimeout(), 100);
    Assert.assertEquals(request.getHeaders().getFirstHeaderStringValue("Authorization"), "Bearer test-access-token");
  }

  @Test
  public void testCrossHostRedirectDoesNotReattachTokenOn401() throws Exception {
    AtomicInteger refreshCount = new AtomicInteger(0);
    Credentials creds = countingRefreshCredentials("initial-token", "refreshed-token", refreshCount);
    List<MockLowLevelHttpRequest> sentRequests = new ArrayList<>();
    MockHttpTransport transport =
        sequenceTransport(
            sentRequests,
            Arrays.asList(
                new MockLowLevelHttpResponse()
                    .setStatusCode(302)
                    .addHeader("Location", "https://evil.test/steal"),
                new MockLowLevelHttpResponse().setStatusCode(401)));

    HttpRequestFactory factory =
        transport.createRequestFactory(new ArtifactRegistryRequestInitializer(creds, 100));
    HttpRequest request =
        factory.buildGetRequest(new GenericUrl("https://us-maven.pkg.dev/proj/repo/a.pom"));
    try {
      request.execute();
      Assert.fail("Expected HttpResponseException");
    } catch (HttpResponseException expected) {
      Assert.assertEquals(401, expected.getStatusCode());
    }

    Assert.assertEquals(2, sentRequests.size());
    Assert.assertEquals(
        "Bearer initial-token", sentRequests.get(0).getFirstHeaderValue("Authorization"));
    Assert.assertNull(sentRequests.get(1).getFirstHeaderValue("Authorization"));
    Assert.assertEquals(0, refreshCount.get());
  }

  @Test
  public void testNonHttpsRedirectDoesNotReattachTokenOn401() throws Exception {
    AtomicInteger refreshCount = new AtomicInteger(0);
    Credentials creds = countingRefreshCredentials("initial-token", "refreshed-token", refreshCount);
    List<MockLowLevelHttpRequest> sentRequests = new ArrayList<>();
    MockHttpTransport transport =
        sequenceTransport(
            sentRequests,
            Arrays.asList(
                new MockLowLevelHttpResponse()
                    .setStatusCode(302)
                    .addHeader("Location", "http://us-maven.pkg.dev/proj/repo/a.pom"),
                new MockLowLevelHttpResponse().setStatusCode(401)));

    HttpRequestFactory factory =
        transport.createRequestFactory(new ArtifactRegistryRequestInitializer(creds, 100));
    HttpRequest request =
        factory.buildGetRequest(new GenericUrl("https://us-maven.pkg.dev/proj/repo/a.pom"));
    try {
      request.execute();
      Assert.fail("Expected HttpResponseException");
    } catch (HttpResponseException expected) {
      Assert.assertEquals(401, expected.getStatusCode());
    }

    Assert.assertEquals(2, sentRequests.size());
    Assert.assertNull(sentRequests.get(1).getFirstHeaderValue("Authorization"));
    Assert.assertEquals(0, refreshCount.get());
  }

  @Test
  public void testSameHost401RefreshesAndStillBlocksSubsequentCrossHostRedirect401()
      throws Exception {
    AtomicInteger refreshCount = new AtomicInteger(0);
    Credentials creds = countingRefreshCredentials("initial-token", "refreshed-token", refreshCount);
    List<MockLowLevelHttpRequest> sentRequests = new ArrayList<>();
    MockHttpTransport transport =
        sequenceTransport(
            sentRequests,
            Arrays.asList(
                new MockLowLevelHttpResponse().setStatusCode(401),
                new MockLowLevelHttpResponse()
                    .setStatusCode(302)
                    .addHeader("Location", "https://evil.test/steal"),
                new MockLowLevelHttpResponse().setStatusCode(401)));

    HttpRequestFactory factory =
        transport.createRequestFactory(new ArtifactRegistryRequestInitializer(creds, 100));
    HttpRequest request =
        factory.buildGetRequest(new GenericUrl("https://us-maven.pkg.dev/proj/repo/a.pom"));
    try {
      request.execute();
      Assert.fail("Expected HttpResponseException");
    } catch (HttpResponseException expected) {
      Assert.assertEquals(401, expected.getStatusCode());
    }

    Assert.assertEquals(3, sentRequests.size());
    Assert.assertEquals(
        "Bearer initial-token", sentRequests.get(0).getFirstHeaderValue("Authorization"));
    Assert.assertEquals(
        "Bearer refreshed-token", sentRequests.get(1).getFirstHeaderValue("Authorization"));
    Assert.assertNull(sentRequests.get(2).getFirstHeaderValue("Authorization"));
    Assert.assertEquals(1, refreshCount.get());
  }

  @Test
  public void testCrossHostRedirectDownloadSucceedsWithoutToken() throws Exception {
    AtomicInteger refreshCount = new AtomicInteger(0);
    Credentials creds = countingRefreshCredentials("initial-token", "refreshed-token", refreshCount);
    List<MockLowLevelHttpRequest> sentRequests = new ArrayList<>();
    MockHttpTransport transport =
        sequenceTransport(
            sentRequests,
            Arrays.asList(
                new MockLowLevelHttpResponse()
                    .setStatusCode(302)
                    .addHeader("Location", "https://storage.googleapis.com/signed-artifact"),
                new MockLowLevelHttpResponse().setStatusCode(200).setContent("artifact-bytes")));

    HttpRequestFactory factory =
        transport.createRequestFactory(new ArtifactRegistryRequestInitializer(creds, 100));
    HttpResponse response =
        factory
            .buildGetRequest(new GenericUrl("https://us-maven.pkg.dev/proj/repo/a.pom"))
            .execute();

    Assert.assertEquals(200, response.getStatusCode());
    Assert.assertEquals("artifact-bytes", response.parseAsString());
    Assert.assertEquals(2, sentRequests.size());
    Assert.assertEquals(
        "Bearer initial-token", sentRequests.get(0).getFirstHeaderValue("Authorization"));
    Assert.assertNull(sentRequests.get(1).getFirstHeaderValue("Authorization"));
    Assert.assertEquals(0, refreshCount.get());
  }

  private static GoogleCredentials countingRefreshCredentials(
      String initialToken, String refreshedToken, AtomicInteger refreshCount) {
    Date future = Date.from(Instant.now().plusSeconds(1000));
    return new GoogleCredentials(new AccessToken(initialToken, future)) {
      @Override
      public AccessToken refreshAccessToken() throws IOException {
        refreshCount.incrementAndGet();
        return new AccessToken(refreshedToken, future);
      }
    };
  }

  private static MockHttpTransport sequenceTransport(
      List<MockLowLevelHttpRequest> sentRequests, List<MockLowLevelHttpResponse> responses) {
    AtomicInteger index = new AtomicInteger(0);
    return new MockHttpTransport() {
      @Override
      public LowLevelHttpRequest buildRequest(String method, String url) {
        int i = index.getAndIncrement();
        MockLowLevelHttpRequest req =
            new MockLowLevelHttpRequest(url) {
              @Override
              public LowLevelHttpResponse execute() {
                return responses.get(i);
              }
            };
        sentRequests.add(req);
        return req;
      }
    };
  }
}
