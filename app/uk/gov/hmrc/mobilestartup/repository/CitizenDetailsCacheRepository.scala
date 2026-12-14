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

import com.mongodb.client.model.ReplaceOptions
import org.mongodb.scala.model.Filters.equal
import org.mongodb.scala.model.Indexes.ascending
import org.mongodb.scala.model.{IndexModel, IndexOptions, Indexes}
import play.api.libs.json.{Format, JsValue, Json}
import uk.gov.hmrc.crypto.{EncryptedValue, PlainText}
import uk.gov.hmrc.mongo.MongoComponent
import uk.gov.hmrc.mongo.play.json.PlayMongoRepository
import uk.gov.hmrc.mongo.play.json.formats.MongoJavatimeFormats

import java.time.Instant
import java.util.concurrent.TimeUnit
import javax.inject.{Inject, Singleton}
import scala.concurrent.{ExecutionContext, Future}
import cats.data.OptionT
import cats.implicits.*
import org.mongodb.scala.bson.conversions.Bson
import play.api.Logger
import uk.gov.hmrc.domain.Nino

protected[repository] case class CitizenDetails(nino: String, details: Option[EncryptedValue], createdAt: Instant = Instant.now())
protected[repository] object CitizenDetails {
  implicit val encryptedValueFormat: Format[EncryptedValue] = Json.format[EncryptedValue]
  implicit val dateFormat: Format[Instant] = MongoJavatimeFormats.instantFormat
  implicit val format: Format[CitizenDetails] = Json.format[CitizenDetails]
}

@Singleton
class CitizenDetailsCacheRepository @Inject()(mongo: MongoComponent, cacheConfig: CacheConfig, crypto: CryptoSupport)(implicit executionContext: ExecutionContext) extends PlayMongoRepository[CitizenDetails] (
  mongoComponent = mongo,
  collectionName = "citizen-details-cache",
  domainFormat   = CitizenDetails.format,
  indexes = Seq(
    IndexModel(ascending("createdAt"),
      IndexOptions()
        .background(false)
        .name("createdAt")
        .expireAfter(cacheConfig.citizenDetailsCacheTtl.getSeconds, TimeUnit.SECONDS)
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
) with Cache[Future, Option[JsValue], String] {

  val logger: Logger = Logger(this.getClass)
  private val cacheEnabled = cacheConfig.citizenDetailsCacheEnabled

  def withCache(nino: String)(provider: => Future[Option[JsValue]]): Future[Option[JsValue]] = {

    if (cacheEnabled) {

      val hashedNino = crypto.hash(nino)
      given queryFilter: Bson = withHashedNino(hashedNino)

      val cachedDetails: OptionT[Future, JsValue] = for {
        details <- OptionT(fetchFromCache())
        decryptedDetails = crypto.decrypt(details, s"$nino:details")
      } yield Json.parse(decryptedDetails)

      cachedDetails.orElseF {
        for {
          maybeDetails <- provider
          encryptedDetails = maybeDetails.map(Json.stringify).map(json => crypto.encrypt(json, s"$nino:details"))
          _ <- saveToCache(hashedNino, encryptedDetails)
        } yield maybeDetails
      }.value

    }
    else {
      provider
    }
  }

  def get(nino: Nino, encrypted: Boolean): Future[Option[String]] = {
    val hashedNino = crypto.hash(nino.value)
    given queryFilter: Bson = withHashedNino(hashedNino)
    fetchFromCache().flatMap {
      case Some(encryptedDetails) =>
        val details = if (encrypted) encryptedDetails.value else crypto.decrypt(encryptedDetails, s"$nino:details")
        Future.successful(Some(details))
      case None => Future.successful(None)
    }
  }

  def add(nino: Nino, details: JsValue): Future[Unit] = {
    val hashedNino = crypto.hash(nino.value)
    given queryFilter: Bson = withHashedNino(hashedNino)
    val encryptedDetails = crypto.encrypt(Json.stringify(details), s"$nino:details")
    saveToCache(hashedNino, Some(encryptedDetails)).map(_ => ())
  }
  
  def delete(nino: Nino): Future[Unit] = {
    val hashedNino = crypto.hash(nino.value)
    val queryFilter = withHashedNino(hashedNino)
    collection.deleteOne(queryFilter).toFuture().map(_ => ())
  }

  private def saveToCache(hashedNino: String, encryptedDetails: Option[EncryptedValue])(using queryFilter: Bson) = {
    collection.replaceOne(queryFilter, CitizenDetails(hashedNino, encryptedDetails), ReplaceOptions().upsert(true)).toFuture()
  }

  private def fetchFromCache()(using queryFilter: Bson) = {
    collection.find(queryFilter).toFuture().map(_.headOption.flatMap(_.details))
  }

  private def withHashedNino(hashedNino: String) = equal("nino", hashedNino)

}
