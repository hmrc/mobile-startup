/*
 * Copyright 2024 HM Revenue & Customs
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

package uk.gov.hmrc.mobilestartup

import org.scalamock.scalatest.MockFactory
import org.scalatest.OptionValues
import play.api.test.{DefaultAwaitTimeout, FutureAwaits}
import uk.gov.hmrc.http.HeaderCarrier
import uk.gov.hmrc.mobilestartup.model.types.JourneyId
import org.scalatest.matchers.should.Matchers
import org.scalatest.wordspec.AnyWordSpecLike
import uk.gov.hmrc.mobilestartup.model.shuttering.{Shuttering, StartupShuttering}

import scala.concurrent.ExecutionContext

trait BaseSpec
    extends AnyWordSpecLike
    with Matchers
    with MockFactory
    with FutureAwaits
    with DefaultAwaitTimeout
    with OptionValues {
  
  implicit lazy val hc: HeaderCarrier = HeaderCarrier()
  implicit lazy val ec: ExecutionContext = scala.concurrent.ExecutionContext.Implicits.global
  
  val journeyId:        JourneyId     = JourneyId.from("7f1b5289-5f4d-4150-93a3-ff02dda28375").toOption.get

  val allShutteringDisabled: StartupShuttering = StartupShuttering(Shuttering.shutteringDisabled, Shuttering.shutteringDisabled)

}
