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


import cats.data.OptionT
import cats.implicits.*
import com.mongodb.client.model.ReplaceOptions
import org.mongodb.scala.bson.conversions.Bson
import org.mongodb.scala.model.Filters.equal
import org.mongodb.scala.model.Indexes.ascending
import org.mongodb.scala.model.{IndexModel, IndexOptions}
import play.api.libs.json.{Format, JsValue, Json}
import uk.gov.hmrc.crypto.EncryptedValue
import uk.gov.hmrc.domain.{Nino, SaUtr}
import uk.gov.hmrc.mongo.MongoComponent
import uk.gov.hmrc.mongo.play.json.PlayMongoRepository
import uk.gov.hmrc.mongo.play.json.formats.MongoJavatimeFormats

import java.time.Instant
import java.util.concurrent.TimeUnit
import javax.inject.{Inject, Singleton}
import scala.concurrent.{ExecutionContext, Future}

protected[repository] case class TaxIds(nino: String, saUtr: Option[EncryptedValue], createdAt: Instant = Instant.now())
protected[repository] object TaxIds {
  implicit val encryptedValueFormat: Format[EncryptedValue] = Json.format[EncryptedValue]
  implicit val dateFormat: Format[Instant] = MongoJavatimeFormats.instantFormat
  implicit val format: Format[TaxIds] = Json.format[TaxIds]
}

@Singleton
class CitizenTaxIdsCacheRepository @Inject()(mongo: MongoComponent, cacheConfig: CacheConfig, crypto: CryptoSupport)(implicit executionContext: ExecutionContext) extends PlayMongoRepository[TaxIds] (
  mongoComponent = mongo,
  collectionName = "citizen-tax-ids-cache",
  domainFormat   = TaxIds.format,
  indexes = Seq(
    IndexModel(ascending("createdAt"),
      IndexOptions()
        .background(false)
        .name("createdAt")
        .expireAfter(cacheConfig.taxIdsCacheTtl.getSeconds, TimeUnit.SECONDS)
    ),
    IndexModel(ascending("nino"),
      IndexOptions()
        .background(false)
        .name("nino")
        .unique(true)
        .sparse(true)
    )
  ),
  replaceIndexes = true
) with Cache[Future, Option[SaUtr], Nino] {

  private val cacheEnabled = cacheConfig.taxIdsCacheEnabled

  def withCache(nino: Nino)(provider: => Future[Option[SaUtr]]): Future[Option[SaUtr]] = {

    if (cacheEnabled) {
      
      val hashedNino = crypto.hash(nino.value)
      given queryFilter: Bson = withHashedNino(hashedNino)

      val cachedSaUtr: OptionT[Future, SaUtr] = for {
        encryptedSaUtr <- OptionT(fetchFromCache())
        decryptedSaUtr = crypto.decrypt(encryptedSaUtr, s"${nino.value}:saUtr")
      } yield SaUtr(decryptedSaUtr)

      cachedSaUtr.orElseF {
        for {
          maybeUtr <- provider
          encryptedUtr = maybeUtr.map(utr => crypto.encrypt(utr.value, s"${nino.value}:saUtr"))
          _ <- saveToCache(hashedNino, encryptedUtr)
        } yield maybeUtr
      }.value

    } else {
      provider
    }

  }

  def get(nino: Nino, encrypted: Boolean): Future[Option[String]] = {
    val hashedNino = crypto.hash(nino.value)
    given queryFilter: Bson = withHashedNino(hashedNino)

    fetchFromCache().flatMap {
      case Some(encryptedSaUtr) =>
        val details = if (encrypted) encryptedSaUtr.value else crypto.decrypt(encryptedSaUtr, s"$nino:saUtr")
        Future.successful(Some(details))
      case None => Future.successful(None)
    }
  }

  def add(nino: Nino, saUtr: SaUtr): Future[Unit] = {
    val hashedNino = crypto.hash(nino.value)
    given queryFilter: Bson = withHashedNino(hashedNino)
    val encryptedUtr = crypto.encrypt(saUtr.value, s"$nino:saUtr")
    saveToCache(hashedNino, Some(encryptedUtr)).map(_ => ())
  }

  def delete(nino: Nino): Future[Unit] = {
    val hashedNino = crypto.hash(nino.value)
    val queryFilter = withHashedNino(hashedNino)
    collection.deleteOne(queryFilter).toFuture().map(_ => ())
  }

  private def saveToCache(hashedNino: String, encryptedUtr: Option[EncryptedValue])(using queryFilter: Bson) = {
    collection.replaceOne(queryFilter, TaxIds(hashedNino, encryptedUtr), ReplaceOptions().upsert(true)).toFuture()
  }

  private def fetchFromCache()(using queryFilter: Bson) = {
    collection.find(queryFilter).toFuture().map(_.headOption.flatMap(_.saUtr))
  }

  private def withHashedNino(hashedNino: String) = equal("nino", hashedNino)
}
