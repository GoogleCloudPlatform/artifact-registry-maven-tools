/*
 * Copyright 2019 Google LLC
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

package com.google.cloud.artifactregistry.auth;

import com.google.auth.Credentials;
import com.google.auth.http.HttpTransportFactory;

import java.io.IOException;

@FunctionalInterface
public interface CredentialProvider {

  Credentials getCredential(CommandExecutor commandExecutor) throws IOException;

  /**
   * Like {@link #getCredential(CommandExecutor)}, but lets the caller supply the
   * {@link HttpTransportFactory} used for any network calls needed to obtain or refresh the
   * credential (for example exchanging a service account key for an access token). Callers behind
   * a proxy should pass a proxy-aware factory so that exchange also goes through the proxy.
   *
   * <p>The default implementation ignores {@code httpTransportFactory} and delegates to
   * {@link #getCredential(CommandExecutor)}, preserving the behavior of existing implementations.
   */
  default Credentials getCredential(CommandExecutor commandExecutor,
      HttpTransportFactory httpTransportFactory) throws IOException {
    return getCredential(commandExecutor);
  }
}
