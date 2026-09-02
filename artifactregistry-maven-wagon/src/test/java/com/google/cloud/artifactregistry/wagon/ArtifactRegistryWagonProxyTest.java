/*
 * Copyright 2026 Google LLC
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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import com.google.api.client.testing.http.MockHttpTransport;
import com.google.api.client.testing.http.MockLowLevelHttpResponse;
import com.google.auth.Credentials;
import com.google.auth.http.HttpTransportFactory;
import com.google.cloud.artifactregistry.auth.CommandExecutor;
import com.google.cloud.artifactregistry.auth.CredentialProvider;
import com.google.cloud.artifactregistry.wagon.ArtifactRegistryWagon.ProxyAuthenticator;
import java.io.IOException;
import java.net.Authenticator.RequestorType;
import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.Proxy;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.maven.wagon.proxy.ProxyInfo;
import org.apache.maven.wagon.repository.Repository;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public class ArtifactRegistryWagonProxyTest {

  private final String REPO_URL = "artifactregistry://maven.pkg.dev/my-project/my-repo";

  @Test
  public void toJavaProxy_returnsNull_whenProxyInfoIsNull() {
    assertNull(ArtifactRegistryWagon.toJavaProxy(null));
  }

  @Test
  public void toJavaProxy_returnsNull_whenHostIsNull() {
    assertNull(ArtifactRegistryWagon.toJavaProxy(new ProxyInfo()));
  }

  @Test
  public void toJavaProxy_buildsHttpProxy_fromHostAndPort() {
    ProxyInfo proxyInfo = new ProxyInfo();
    proxyInfo.setHost("proxy.example.com");
    proxyInfo.setPort(8080);

    Proxy proxy = ArtifactRegistryWagon.toJavaProxy(proxyInfo);

    assertEquals(Proxy.Type.HTTP, proxy.type());
    assertEquals(InetSocketAddress.createUnresolved("proxy.example.com", 8080), proxy.address());
  }

  @Test
  public void proxyAuthenticator_returnsCredentials_forMatchingProxyChallenge() {
    ProxyInfo proxyInfo = new ProxyInfo();
    proxyInfo.setHost("proxy.example.com");
    proxyInfo.setPort(8080);
    proxyInfo.setUserName("proxy-user");
    proxyInfo.setPassword("proxy-pass");

    PasswordAuthentication auth = new ProxyAuthenticator(proxyInfo)
        .resolve(RequestorType.PROXY, "proxy.example.com", 8080);

    assertEquals("proxy-user", auth.getUserName());
    assertArrayEquals("proxy-pass".toCharArray(), auth.getPassword());
  }

  @Test
  public void proxyAuthenticator_ignoresServerChallenges() {
    ProxyInfo proxyInfo = new ProxyInfo();
    proxyInfo.setHost("proxy.example.com");
    proxyInfo.setPort(8080);
    proxyInfo.setUserName("proxy-user");
    proxyInfo.setPassword("proxy-pass");

    assertNull(new ProxyAuthenticator(proxyInfo)
        .resolve(RequestorType.SERVER, "proxy.example.com", 8080));
  }

  @Test
  public void proxyAuthenticator_ignoresChallengesFromOtherHostsOrPorts() {
    ProxyInfo proxyInfo = new ProxyInfo();
    proxyInfo.setHost("proxy.example.com");
    proxyInfo.setPort(8080);
    proxyInfo.setUserName("proxy-user");
    proxyInfo.setPassword("proxy-pass");

    assertNull(new ProxyAuthenticator(proxyInfo)
        .resolve(RequestorType.PROXY, "other-host.example.com", 8080));
    assertNull(new ProxyAuthenticator(proxyInfo)
        .resolve(RequestorType.PROXY, "proxy.example.com", 9090));
  }

  @Test
  public void proxyAuthenticator_usesEmptyPassword_whenNoneConfigured() {
    ProxyInfo proxyInfo = new ProxyInfo();
    proxyInfo.setHost("proxy.example.com");
    proxyInfo.setPort(8080);
    proxyInfo.setUserName("proxy-user");

    PasswordAuthentication auth = new ProxyAuthenticator(proxyInfo)
        .resolve(RequestorType.PROXY, "proxy.example.com", 8080);

    assertArrayEquals(new char[0], auth.getPassword());
  }

  @Test
  public void connect_passesItsHttpTransportFactory_toCredentialProvider() throws Exception {
    MockHttpTransport transport = new MockHttpTransport.Builder()
        .setLowLevelHttpResponse(new MockLowLevelHttpResponse())
        .build();
    HttpTransportFactory factory = () -> transport;
    AtomicReference<HttpTransportFactory> capturedFactory = new AtomicReference<>();

    ArtifactRegistryWagon wagon = new ArtifactRegistryWagon();
    wagon.setHttpTransportFactory(factory);
    wagon.setCredentialProvider(new CapturingCredentialProvider(capturedFactory));
    wagon.connect(new Repository("my-repo", REPO_URL));

    assertSame(
        "the wagon's HttpTransportFactory should reach the CredentialProvider so that "
            + "credential refreshes (e.g. OAuth2 token exchange) also go through the proxy",
        factory, capturedFactory.get());
  }

  /**
   * A {@link CredentialProvider} that only implements the legacy single-arg overload, to confirm
   * the default method still delegates to it when a caller has not been updated.
   */
  @Test
  public void connect_toleratesLegacyCredentialProvider() throws Exception {
    MockHttpTransport transport = new MockHttpTransport.Builder()
        .setLowLevelHttpResponse(new MockLowLevelHttpResponse())
        .build();
    ArtifactRegistryWagon wagon = new ArtifactRegistryWagon();
    wagon.setHttpTransportFactory(() -> transport);
    wagon.setCredentialProvider(
        (CredentialProvider) commandExecutor -> {
          throw new IOException("no credentials in this test");
        });

    // Should not throw: openConnectionInternal() swallows the IOException and falls back to an
    // unauthenticated request factory, same as before this change.
    wagon.connect(new Repository("my-repo", REPO_URL));
  }

  private static class CapturingCredentialProvider implements CredentialProvider {

    private final AtomicReference<HttpTransportFactory> capturedFactory;

    CapturingCredentialProvider(AtomicReference<HttpTransportFactory> capturedFactory) {
      this.capturedFactory = capturedFactory;
    }

    @Override
    public Credentials getCredential(CommandExecutor commandExecutor) throws IOException {
      throw new IOException("expected the two-arg overload to be used");
    }

    @Override
    public Credentials getCredential(CommandExecutor commandExecutor,
        HttpTransportFactory httpTransportFactory) throws IOException {
      capturedFactory.set(httpTransportFactory);
      throw new IOException("no real credentials needed for this test");
    }
  }
}
