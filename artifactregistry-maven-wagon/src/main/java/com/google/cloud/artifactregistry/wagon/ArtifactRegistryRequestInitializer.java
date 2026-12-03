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
import com.google.api.client.http.HttpRequestInitializer;
import com.google.api.client.http.HttpResponse;
import com.google.api.client.http.HttpUnsuccessfulResponseHandler;
import com.google.auth.Credentials;
import com.google.auth.http.HttpCredentialsAdapter;
import java.io.IOException;

/**
 * ArtifactRegistryRequestInitializer initializes outbound requests with the provided credentials and read timeout. 
 */
public class ArtifactRegistryRequestInitializer implements HttpRequestInitializer {

  private final HttpCredentialsAdapter credentialsAdapter;
  private final int readTimeout;

  ArtifactRegistryRequestInitializer(Credentials credentials, int readTimeout) {
    this.credentialsAdapter = new HttpCredentialsAdapter(credentials);
    this.readTimeout = readTimeout;
  }

  @Override
  public void initialize(HttpRequest request) throws IOException {
    this.credentialsAdapter.initialize(request);
    request.setReadTimeout(readTimeout);
    final String initialHost = request.getUrl() != null ? request.getUrl().getHost() : null;
    request.setUnsuccessfulResponseHandler(
        new HttpUnsuccessfulResponseHandler() {
          @Override
          public boolean handleResponse(
              HttpRequest req, HttpResponse response, boolean supportsRetry) throws IOException {
            GenericUrl currentUrl = req.getUrl();
            if (currentUrl == null
                || !"https".equalsIgnoreCase(currentUrl.getScheme())
                || initialHost == null
                || !initialHost.equalsIgnoreCase(currentUrl.getHost())
                || (currentUrl.getPort() != -1 && currentUrl.getPort() != 443)
                || currentUrl.getUserInfo() != null) {
              return false;
            }
            try {
              return credentialsAdapter.handleResponse(req, response, supportsRetry);
            } finally {
              // HttpCredentialsAdapter.handleResponse calls its own initialize(),
              // which resets unsuccessfulResponseHandler to the unwrapped adapter.
              req.setUnsuccessfulResponseHandler(this);
            }
          }
        });
  }
}
