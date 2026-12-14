import sbt._

object AppDependencies {

  private val bootstrapPlayVersion = "10.9.0"
  private val domainVersion        = "13.0.0"
  private val playHmrcApiVersion   = "9.0.0"
  private val taxYearVersion       = "6.0.0"
  private val refinedVersion       = "0.11.4"
  private val catsCoreVersion      = "2.13.0"
  private val scalaMockVersion     = "7.5.5"
  private val scalaCheckVersion    = "3.2.18.0"
  private val hmrcMongoVersion     = "2.14.0"

  val compile: Seq[ModuleID] = Seq(
    "uk.gov.hmrc"       %% "bootstrap-backend-play-30" % bootstrapPlayVersion,
    "uk.gov.hmrc"       %% "play-hmrc-api-play-30"     % playHmrcApiVersion,
    "uk.gov.hmrc"       %% "tax-year"                  % taxYearVersion,
    "uk.gov.hmrc"       %% "domain-play-30"            % domainVersion,
    "org.typelevel"     %% "cats-core"                 % catsCoreVersion,
    "eu.timepit"        %% "refined"                   % refinedVersion,
    "uk.gov.hmrc.mongo" %% "hmrc-mongo-play-30"        % hmrcMongoVersion
  )

  trait TestDependencies {
    lazy val scope: String        = "test"
    lazy val test:  Seq[ModuleID] = ???
  }

  private def testCommon(scope: String) = Seq(
    "uk.gov.hmrc"       %% "bootstrap-test-play-30"  % bootstrapPlayVersion % scope,
    "uk.gov.hmrc.mongo" %% "hmrc-mongo-test-play-30" % hmrcMongoVersion     % scope
  )

  object Test {

    def apply(): Seq[ModuleID] =
      new TestDependencies {

        override lazy val test: Seq[ModuleID] = testCommon(scope) ++ Seq(
            "org.scalamock"     %% "scalamock"       % scalaMockVersion  % scope,
            "org.scalatestplus" %% "scalacheck-1-17" % scalaCheckVersion % scope
          )
      }.test
  }

  object IntegrationTest {

    def apply(): Seq[ModuleID] =
      new TestDependencies {

        override lazy val scope: String = "it"

        override lazy val test: Seq[ModuleID] = testCommon(scope)
      }.test
  }

  def apply(): Seq[ModuleID] = compile ++ Test() ++ IntegrationTest()

}
