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
import org.mongodb.scala.model.{IndexModel, IndexOptions}
import play.api.libs.json.{Format, JsValue, Json}
import uk.gov.hmrc.domain.{Nino, SaUtr}
import uk.gov.hmrc.mongo.MongoComponent
import uk.gov.hmrc.mongo.play.json.PlayMongoRepository
import uk.gov.hmrc.mongo.play.json.formats.MongoJavatimeFormats

import java.time.Instant
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import scala.concurrent.{ExecutionContext, Future}

protected[repository] case class TaxIds(nino: String, saUtr: Option[SaUtr], createdAt: Instant = Instant.now())
protected[repository] object TaxIds {
  implicit val dateFormat: Format[Instant] = MongoJavatimeFormats.instantFormat
  implicit val format: Format[TaxIds] = Json.format[TaxIds]
}

class CitizenTaxIdsRepository @Inject() (mongo: MongoComponent, cacheConfig: CacheConfig, crypto: CryptoSupport)(implicit executionContext: ExecutionContext) extends PlayMongoRepository[TaxIds] (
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

    if(cacheEnabled) {
      val hashedNino = crypto.hash(nino.value)
      val queryFilter = withHashedNino(hashedNino)

      val cachedTaxIds = collection
        .find(queryFilter)
        .toFuture()
        .map(_.headOption)

      cachedTaxIds.flatMap {
        case Some(taxIds) => Future.successful(taxIds.saUtr)
        case None => provider.flatMap(utrOpt => {
          //TODO: Encrypt utr before storing in cache
          collection.replaceOne(queryFilter, TaxIds(hashedNino, utrOpt), ReplaceOptions().upsert(true))
            .toFuture()
            .map(_ => utrOpt)
        })
      }

    } else {
      provider
    }

  }

  private def withHashedNino(hashedNino: String) = equal("nino", hashedNino)
}
