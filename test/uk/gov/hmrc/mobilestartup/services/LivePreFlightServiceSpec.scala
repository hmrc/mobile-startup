/*
 * Copyright 2025 HM Revenue & Customs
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

package uk.gov.hmrc.mobilestartup.services

import play.api.libs.json.JsValue
import uk.gov.hmrc.auth.core.{AuthConnector, Enrolment, EnrolmentIdentifier, Enrolments}
import uk.gov.hmrc.domain.{Nino, SaUtr, TaxIds}
import uk.gov.hmrc.http.{HeaderCarrier, UpstreamErrorResponse}
import uk.gov.hmrc.mobilestartup.connectors.{GenericConnector, RateLimitedException, RateLimiter}
import uk.gov.hmrc.mobilestartup.model.{Activated, CidPerson, EnrolmentStoreResponse, NoEnrolment, NotYetActivated, WrongAccount}
import uk.gov.hmrc.mobilestartup.BaseSpec
import uk.gov.hmrc.mobilestartup.model.types.JourneyId
import uk.gov.hmrc.mobilestartup.repository.Cache
import uk.gov.hmrc.play.audit.http.connector.AuditConnector

import scala.concurrent.{ExecutionContext, Future}

class LivePreFlightServiceSpec extends BaseSpec {

  override val journeyId:   JourneyId                              = JourneyId.from("7f1b5289-5f4d-4150-93a3-ff02dda28375").toOption.get
  val nino:                 Nino                                   = Nino("CS700100A")
  val saUtr:                SaUtr                                  = SaUtr("123123123")
  val mockGenericConnector: GenericConnector[Future]               = mock[GenericConnector[Future]]
  val mockAuditConnector:   AuditConnector                         = mock[AuditConnector]
  val mockAuthConnnector:   AuthConnector                          = mock[AuthConnector]
  val mockAuditService:     AuditService                           = mock[AuditService]
  val mockRateLimiter:      RateLimiter                            = mock[RateLimiter]
  val noOpCache: Cache[Future, Option[SaUtr], Nino] = new Cache[Future, Option[SaUtr], Nino] {
    override def withCache(key: Nino)(provider: => Future[Option[SaUtr]]): Future[Option[SaUtr]] = provider
  }

  private def service(
    confLevel:            Int,
    annualTaxSummaryLink: Boolean = false,
    cache: Cache[Future, Option[SaUtr], Nino] = noOpCache
  ) = new LivePreFlightService(
    genericConnector                = mockGenericConnector,
    auditConnector                  = mockAuditConnector,
    authConnector                   = mockAuthConnnector,
    appName                         = "mobile-startup",
    confLevel                       = confLevel,
    showATSLink                     = annualTaxSummaryLink,
    multipleGGIDCheckEnabledIos     = false,
    multipleGGIDCheckEnabledAndroid = false,
    storeReviewAccountInternalId    = "INT1234",
    appTeamAccountInternalId        = "ATMInt1234",
    rateLimiter                     = mockRateLimiter,
    saUtrCache                      = cache,
    auditService                    = mockAuditService
  )

  private def mockGetUtrFromCID(response: Future[CidPerson]) =
    (mockGenericConnector
      .cidGet(_: String, _: String, _: HeaderCarrier))
      .expects(*, *, *)
      .returning(response)

  private def mockDoesUtrHavePrincipalIds(response: Future[EnrolmentStoreResponse]) =
    (mockGenericConnector
      .enrolmentStoreGet(_: String, _: String, _: HeaderCarrier))
      .expects(*, *, *)
      .returning(response)

  private def mockNotRateLimited() =
    (() => mockRateLimiter.mayProceed())
      .expects()
      .returns(true)

  private def mockRateLimited() =
    (() => mockRateLimiter.mayProceed())
      .expects()
      .returns(false)

  private def mockSaUtrCacheHit(response: Future[Option[SaUtr]]) = new Cache[Future, Option[SaUtr], Nino]() {
    override def withCache(key: Nino)(provider: => Future[Option[SaUtr]]): Future[Option[SaUtr]] = response
  }

  "getUTR" should {
    "return some utr if only IR-SA enrollment is there" in {
      val livePreFlightService = service(250)
      val result: Future[Option[Utr]] = livePreFlightService.getUtr(
        Some(saUtr),
        Some(nino),
        Enrolments(
          Set(
            Enrolment(key = "IR-SA", identifiers = Seq(EnrolmentIdentifier("UTR", saUtr.value)), state = "Activated")
          )
        )
      )
      await(result) shouldBe (Some(Utr(Some(saUtr), Activated, None)))
    }

    "return some utr if both  IR-SA and MTD enrollment are there" in {
      val livePreFlightService = service(250)
      val result: Future[Option[Utr]] = livePreFlightService.getUtr(
        Some(saUtr),
        Some(nino),
        Enrolments(
          Set(
            Enrolment(key         = "IR-SA", identifiers = Seq(EnrolmentIdentifier("UTR", saUtr.value)), state = "Activated"),
            Enrolment(key         = "HMRC-MTD-ID",
                      identifiers = Seq(EnrolmentIdentifier("MTDITID", saUtr.value)),
                      state       = "Activated")
          )
        )
      )
      await(result) shouldBe (Some(Utr(Some(saUtr), Activated, None)))
    }

    "return some utr if only MTD enrollment is  there and utr is also there" in {
      val livePreFlightService = service(250)
      val result: Future[Option[Utr]] = livePreFlightService.getUtr(
        Some(saUtr),
        Some(nino),
        Enrolments(
          Set(
            Enrolment(key         = "HMRC-MTD-ID",
                      identifiers = Seq(EnrolmentIdentifier("MTDITID", saUtr.value)),
                      state       = "Activated")
          )
        )
      )
      await(result) shouldBe (Some(Utr(Some(saUtr), Activated, None)))
    }

    "return some utr with NOt activated status if no enrolments are present but utr is there" in {
      val livePreFlightService = service(250)
      val result: Future[Option[Utr]] = livePreFlightService.getUtr(
        Some(saUtr),
        Some(nino),
        Enrolments(
          Set.empty
        )
      )
      await(result) shouldBe (Some(Utr(Some(saUtr), NotYetActivated, NotYetActivated.link)))
    }

    "return Not Found UTR when No enrolment present and no utr present and no utr from citizen details" in {
      val livePreFlightService = service(250)

      val cidPerson = CidPerson(
        TaxIds(
          Set(
            nino
          )
        )
      )
      mockGetUtrFromCID(Future.successful(cidPerson))
      mockNotRateLimited()
      val result: Future[Option[Utr]] = livePreFlightService.getUtr(
        None,
        Some(nino),
        Enrolments(
          Set.empty
        )
      )
      await(result) shouldBe Some(Utr.noUtr)
    }

    "return Not Found UTR when no enrolment present and no utr present and cached 'no utr' result from citizen details" in {
      val fixedCache = mockSaUtrCacheHit(Future.successful(Some(SaUtr("NOT_FOUND"))))
      val livePreFlightService = service(confLevel = 250, cache = fixedCache)
      val result: Future[Option[Utr]] = livePreFlightService.getUtr(
        None,
        Some(nino),
        Enrolments(
          Set.empty
        )
      )
      await(result) shouldBe Some(Utr.noUtr)
    }

    "return None when No enrolment present and no utr present and some utr from citizen details and failed response from enrolment-store-proxy" in {
      val livePreFlightService = service(250)

      val cidPerson = CidPerson(
        TaxIds(
          Set(
            nino,
            saUtr
          )
        )
      )

      val enrolmentStoreResponse = EnrolmentStoreResponse(
        Seq.empty
      )
      mockGetUtrFromCID(Future.successful(cidPerson))
      mockDoesUtrHavePrincipalIds(Future.failed(UpstreamErrorResponse("error", 500)))
      mockNotRateLimited()
      val result: Future[Option[Utr]] = livePreFlightService.getUtr(
        None,
        Some(nino),
        Enrolments(
          Set.empty
        )
      )
      await(result) shouldBe None
    }

    "return None when no enrolment present and no utr present and unhandled UpstreamErrorResponse from citizen-details" in {
      val livePreFlightService = service(250)
      mockNotRateLimited()
      mockGetUtrFromCID(Future.failed(UpstreamErrorResponse("error", 500)))
      val result: Future[Option[Utr]] = livePreFlightService.getUtr(
        None,
        Some(nino),
        Enrolments(
          Set.empty
        )
      )
      await(result) shouldBe None
    }

    "return None when no enrolment present and no utr present and None cached from citizen-details" in {
      val fixedCache = mockSaUtrCacheHit(Future.successful(None))
      val livePreFlightService = service(confLevel = 250, cache = fixedCache)
      val result: Future[Option[Utr]] = livePreFlightService.getUtr(
        None,
        Some(nino),
        Enrolments(
          Set.empty
        )
      )
      await(result) shouldBe None
    }

    "return some Utr if no enrolment present , no utr, citizen details give some utr and false from does utrHavePrincipalIds " in {
      val livePreFlightService = service(250)

      val cidPerson = CidPerson(
        TaxIds(
          Set(
            nino,
            saUtr
          )
        )
      )

      val enrolmentStoreResponse = EnrolmentStoreResponse(
        Seq.empty
      )
      mockGetUtrFromCID(Future.successful(cidPerson))
      mockDoesUtrHavePrincipalIds(Future.successful(enrolmentStoreResponse))
      mockNotRateLimited()
      val result: Future[Option[Utr]] = livePreFlightService.getUtr(
        None,
        Some(nino),
        Enrolments(
          Set.empty
        )
      )
      await(result) shouldBe Some(Utr(Some(saUtr), NoEnrolment, NoEnrolment.link))
    }

    "return some Utr if no enrolment present , no utr, citizen details give some utr and true from does utrHavePrincipalIds " in {
      val livePreFlightService = service(250)

      val cidPerson = CidPerson(
        TaxIds(
          Set(
            nino,
            saUtr
          )
        )
      )

      val enrolmentStoreResponse = EnrolmentStoreResponse(
        Seq("id1")
      )
      mockGetUtrFromCID(Future.successful(cidPerson))
      mockDoesUtrHavePrincipalIds(Future.successful(enrolmentStoreResponse))
      mockNotRateLimited()
      val result: Future[Option[Utr]] = livePreFlightService.getUtr(
        None,
        Some(nino),
        Enrolments(
          Set.empty
        )
      )
      await(result) shouldBe Some(Utr(Some(saUtr), WrongAccount, WrongAccount.link))
    }

    "return some utr, no enrolment present, no utr, cached citizen details call gave some utr" in {
      val fixedCache = mockSaUtrCacheHit(Future.successful(Some(saUtr)))
      val livePreFlightService = service(confLevel = 250, cache = fixedCache)

      val enrolmentStoreResponse = EnrolmentStoreResponse(
        Seq.empty
      )
      mockDoesUtrHavePrincipalIds(Future.successful(enrolmentStoreResponse))
      val result: Future[Option[Utr]] = livePreFlightService.getUtr(
        None,
        Some(nino),
        Enrolments(
          Set.empty
        )
      )
      await(result) shouldBe Some(Utr(Some(saUtr), NoEnrolment, NoEnrolment.link))
    }

    "return Activated UTR when coming from MTD enrolment and skip principalId check" in {
      val livePreFlightService = service(250)

      val cidPerson = CidPerson(
        TaxIds(
          Set(
            nino,
            saUtr
          )
        )
      )

      mockGetUtrFromCID(Future.successful(cidPerson))
      mockNotRateLimited()

      val result: Future[Option[Utr]] = livePreFlightService.getUtr(
        None,
        Some(nino),
        Enrolments(
          Set(
            Enrolment(key         = "HMRC-MTD-ID",
                      identifiers = Seq(EnrolmentIdentifier("MTDITID", "1222")),
                      state       = "Activated")
          )
        )
      )
      await(result) shouldBe (Some(Utr(Some(saUtr), Activated, None)))
    }

    "return Activated UTR and skip CID call when both MTD and IR-SA enrolment are present" in {
      val livePreFlightService = service(250)

      val cidPerson = CidPerson(
        TaxIds(
          Set(
            nino,
            saUtr
          )
        )
      )

      val enrolmentStoreResponse = EnrolmentStoreResponse(
        Seq("id1")
      )
      mockGetUtrFromCID(Future.successful(cidPerson)).never()
      mockDoesUtrHavePrincipalIds(Future.successful(enrolmentStoreResponse)).never()

      val result: Future[Option[Utr]] = livePreFlightService.getUtr(
        Some(saUtr),
        Some(nino),
        Enrolments(
          Set(
            Enrolment(key         = "HMRC-MTD-ID",
                      identifiers = Seq(EnrolmentIdentifier("MTDITID", "1222")),
                      state       = "Activated"),
            Enrolment(key         = "IR-SA", identifiers = Seq(EnrolmentIdentifier("UTR", saUtr.value)), state = "Activated")
          )
        )
      )
      await(result) shouldBe (Some(Utr(Some(saUtr), Activated, None)))
    }

    "propagate RateLimitedException when cid request is rate limited" in {
      val livePreFlightService = service(250)

      mockRateLimited()

      intercept[RateLimitedException] {
        await(
          livePreFlightService.getUtr(
            None,
            Some(nino),
            Enrolments(
              Set.empty
            )
          )
        )
      }
    }
  }
}
