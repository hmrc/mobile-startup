/*
 * Copyright 2026 HM Revenue & Customs
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package uk.gov.hmrc.mobilestartup.repository

import play.api.Configuration
import uk.gov.hmrc.crypto.{AdDecrypter, AdEncrypter, EncryptedValue, Hasher, OnewayCryptoFactory, PlainText, Sha512Crypto, SymmetricCryptoFactory, Verifier}

import javax.inject.{Inject, Singleton}

@Singleton
protected[repository] class CryptoSupport @Inject() (private val config: Configuration) {

  private lazy val hasher: Hasher = OnewayCryptoFactory.shaCryptoFromConfig("mongodb.encryption", config.underlying)
  private lazy val cipher: AdEncrypter & AdDecrypter = SymmetricCryptoFactory.aesGcmAdCryptoFromConfig("mongodb.encryption", config.underlying)

  def hash(value: String): String = hasher.hash(PlainText(value)).value
  def encrypt(value: String, associatedText: String): EncryptedValue = cipher.encrypt(value, associatedText)
  def decrypt(value: EncryptedValue, associatedText: String): String = cipher.decrypt(value, associatedText)

}
