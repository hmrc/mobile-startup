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

package uk.gov.hmrc.mobilestartup.controllers.test

import play.api.libs.json.JsValue
import play.api.mvc.{Action, AnyContent, ControllerComponents, Request}
import uk.gov.hmrc.domain.{Nino, SaUtr}
import uk.gov.hmrc.mobilestartup.repository.{CitizenDetailsCacheRepository, CitizenTaxIdsCacheRepository}
import uk.gov.hmrc.play.bootstrap.backend.controller.BackendBaseController

import javax.inject.Inject
import scala.concurrent.ExecutionContext

class TestController @Inject() (
                                 detailsCacheRepository: CitizenDetailsCacheRepository,
                                 taxIdsCacheRepository: CitizenTaxIdsCacheRepository,
                                 val controllerComponents: ControllerComponents
                               )(implicit ec: ExecutionContext)
  extends BackendBaseController {
  
  def getCitizenDetailsCacheEntry(nino: String, encrypted: Boolean): Action[AnyContent] = Action.async {
    detailsCacheRepository.get(Nino(nino), encrypted).map {
      case Some(details) => Ok(details)
      case None => NotFound
    }
  }

  def putCitizenDetailsCacheEntry(nino: String): Action[AnyContent] = Action.async { (request: Request[AnyContent]) =>
    val details = request.body.asJson.get
    detailsCacheRepository.add(Nino(nino), details).map(_ => Ok)
  }

  def deleteCitizenDetailsCacheEntry(nino: String): Action[AnyContent] = Action.async {
    detailsCacheRepository.delete(Nino(nino)).map(_ => Ok)
  }

  def getSaUtrCacheEntry(nino: String, encrypted: Boolean): Action[AnyContent] = Action.async {
    taxIdsCacheRepository.get(Nino(nino), encrypted).map {
      case Some(details) => Ok(details)
      case None => NotFound
    }
  }

  def putSaUtrCacheEntry(nino: String): Action[AnyContent] = Action.async { (request: Request[AnyContent]) =>
    val saUtr = (request.body.asJson.get \ "saUtr").as[String]
    taxIdsCacheRepository.add(Nino(nino), SaUtr(saUtr)).map(_ => Ok)
  }

  def deleteSaUtrCacheEntry(nino: String): Action[AnyContent] = Action.async {
    taxIdsCacheRepository.delete(Nino(nino)).map(_ => Ok)
  }

}
