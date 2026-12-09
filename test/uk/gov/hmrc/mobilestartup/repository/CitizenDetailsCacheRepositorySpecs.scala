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

import com.typesafe.config.ConfigFactory
import org.scalatest.Outcome
import play.api.Configuration
import play.api.libs.json.{JsValue, Json}
import uk.gov.hmrc.crypto.EncryptedValue
import uk.gov.hmrc.mobilestartup.BaseSpec
import uk.gov.hmrc.mobilestartup.repository.CitizenDetailsCacheRepositorySpecs.createConfig
import uk.gov.hmrc.mongo.test.DefaultPlayMongoRepositorySupport

import scala.concurrent.Future

object CitizenDetailsCacheRepositorySpecs {

  def createConfig(enabled: Boolean) =
    Configuration(ConfigFactory.parseString(s"""
                                               |citizenDetailsCache.ttl=1d
                                               |citizenDetailsCache.enabled=$enabled
                                               |""".stripMargin))

}

class DisabledCitizenDetailsCacheRepositorySpec extends BaseSpec with DefaultPlayMongoRepositorySupport[CitizenDetails] {


  private val nino = "CS700100A"
  private val mockCrypto = mock[CryptoSupport]
  private val config = CacheConfig(createConfig(false))
  private val mockRemote = mockFunction[Future[Option[JsValue]]]

  override val repository: CitizenDetailsCacheRepository = new CitizenDetailsCacheRepository(mongoComponent, config, mockCrypto)

  "Disabled CitizenDetailsCacheRepository" should {

    "fetch and return remote result N times for N consecutive calls " in {

      val calls = 3

      val expectedResult = Some(Json.obj("a" -> 1))

      mockRemote.expects()
        .returning(Future.successful(expectedResult))
        .repeated(calls)

      for (_ <- 1 to calls) {
        val result = await(repository.withCache(nino)(mockRemote()))
        result should be(expectedResult)
      }

    }

    "propagate remote error" in {

      mockRemote.expects().returning(Future.failed(new RuntimeException("thrown for testing")))

      val exception = intercept[RuntimeException] {
        await(repository.withCache(nino)(mockRemote()))
      }

      exception.getMessage should be("thrown for testing")
    }

  }

  override def withFixture(test: NoArgTest): Outcome = super.withFixture(test)
}

class EnabledCitizenDetailsCacheRepositorySpec extends BaseSpec with DefaultPlayMongoRepositorySupport[CitizenDetails] {

  private val nino = "CS700100A"
  private val mockCrypto = mock[CryptoSupport]
  private val config = CacheConfig(createConfig(true))
  private val mockRemote = mockFunction[Future[Option[JsValue]]]

  override val repository: CitizenDetailsCacheRepository = new CitizenDetailsCacheRepository(mongoComponent, config, mockCrypto)

  "Enabled CitizenDetailsCacheRepository" should {

    "fetch and return remote result once for N consecutive calls" in {

      val calls = 3
      val json =
        """{
          |    "firstName": "Angus",
          |    "lastName": "Smith",
          |    "name": "Angus John Smith",
          |    "address": {
          |      "line1": "123456",
          |      "line2": "23456",
          |      "line3": "3456",
          |      "line4": "456",
          |      "line5": "55555",
          |      "postcode": "98765",
          |      "country": "Test Country"
          |    }
          |  }
          |""".stripMargin
      val expectedResult = Some(Json.parse(json))

      (mockCrypto.hash(_: String))
        .expects(nino)
        .returning("hashed-value")
        .atLeastOnce()

      (mockCrypto.encrypt(_: String, _: String))
        .expects(*, s"$nino:details")
        .returning(EncryptedValue("encrypted-value", ""))
        .once()

      (mockCrypto.decrypt(_: EncryptedValue, _: String))
        .expects(EncryptedValue("encrypted-value", ""), s"$nino:details")
        .returning(json)
        .repeated(calls - 1)

      mockRemote.expects()
        .returning(Future.successful(expectedResult))
        .once()

      for (_ <- 1 to calls) {
        val result = await(repository.withCache(nino)(mockRemote()))
        result should be(expectedResult)
      }
    }

    "propagate remote error" in {

      (mockCrypto.hash(_: String))
        .expects(nino)
        .returning("hashed-value")

      mockRemote.expects().returning(Future.failed(new RuntimeException("thrown for testing")))

      val exception = intercept[RuntimeException] {
        await(repository.withCache(nino)(mockRemote()))
      }

      exception.getMessage should be("thrown for testing")
    }


  }

  override def withFixture(test: NoArgTest): Outcome = super.withFixture(test)
}
