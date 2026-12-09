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
import uk.gov.hmrc.crypto.EncryptedValue
import uk.gov.hmrc.domain.{Nino, SaUtr}
import uk.gov.hmrc.mobilestartup.BaseSpec
import uk.gov.hmrc.mobilestartup.repository.CitizenTaxIdsCacheRepositorySpecs.createConfig
import uk.gov.hmrc.mongo.test.DefaultPlayMongoRepositorySupport

import scala.concurrent.Future

object CitizenTaxIdsCacheRepositorySpecs {

  def createConfig(enabled: Boolean) =
    Configuration(ConfigFactory.parseString(s"""
                                               |taxIdsCache.ttl=1d
                                               |taxIdsCache.enabled=$enabled
                                               |""".stripMargin))

}

class DisabledCitizenTaxIdsCacheRepositorySpec extends BaseSpec with DefaultPlayMongoRepositorySupport[TaxIds] {


  private val nino = Nino("CS700100A")
  private val mockCrypto = mock[CryptoSupport]
  private val config = CacheConfig(createConfig(false))
  private val mockRemote = mockFunction[Future[Option[SaUtr]]]

  override val repository: CitizenTaxIdsRepository = new CitizenTaxIdsRepository(mongoComponent, config, mockCrypto)

  "Disabled CitizenTaxIdsRepository" should {

    "fetch and return remote result N times for N consecutive calls " in {

      val calls = 3

      val expectedResult = Some(SaUtr("1234567890"))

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

class EnabledCitizenTaxIdsCacheRepositorySpec extends BaseSpec with DefaultPlayMongoRepositorySupport[TaxIds] {

  private val nino = Nino("CS700100A")
  private val mockCrypto = mock[CryptoSupport]
  private val config = CacheConfig(createConfig(true))
  private val mockRemote = mockFunction[Future[Option[SaUtr]]]

  override val repository: CitizenTaxIdsRepository = new CitizenTaxIdsRepository(mongoComponent, config, mockCrypto)

  "Enabled CitizenTaxIdsRepository" should {

    "fetch and return remote result once for N consecutive calls" in {

      val calls = 3

      val saUtr = "1234567890"
      val expectedResult = Some(SaUtr(saUtr))

      (mockCrypto.hash(_: String))
        .expects(nino.value)
        .returning("hashed-value")
        .atLeastOnce()

      (mockCrypto.encrypt(_: String, _:String))
        .expects(saUtr, s"${nino.value}:saUtr")
        .returning(EncryptedValue("encrypted-value", ""))
        .once()

      (mockCrypto.decrypt(_: EncryptedValue, _: String))
        .expects(EncryptedValue("encrypted-value", ""), s"${nino.value}:saUtr")
        .returning(saUtr)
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
        .expects(nino.value)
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
