package tickets4sale

import zio.*
import zio.test.*
import zio.test.Assertion.*
import zio.config.typesafe.TypesafeConfigProvider

object AppConfigSpec extends ZIOSpecDefault {

  val validConfig = AppConfig(
    genres = List(GenreConfig("Drama", BigDecimal(40))),
    discountStartDay = 81,
    showRunDays = 100,
    inventoryFile = "shows.csv",
    ticketsPerDay = 50,
    discountPercent = 20
  )

  def spec = suite("AppConfigSpec")(
    suite("validate")(
      test("fails when ticketsPerDay <= 0") {
        for {
          error <- validConfig.copy(ticketsPerDay = 0).validate().flip
        } yield assertTrue(error.asInstanceOf[ConfigError.InvalidConfig].violations.contains("ticketsPerDay > 0"))
      },
      test("fails when showRunDays <= 0") {
        for {
          error <- validConfig.copy(showRunDays = 0).validate().flip
        } yield assertTrue(error.asInstanceOf[ConfigError.InvalidConfig].violations.contains("showRunDays > 0"))
      },
      test("fails when discountStartDay < 1") {
        for {
          error <- validConfig.copy(discountStartDay = 0).validate().flip
        } yield assertTrue(error.asInstanceOf[ConfigError.InvalidConfig].violations.contains("discountStartDay >= 1"))
      },
      test("fails when discountStartDay > showRunDays") {
        for {
          error <- validConfig.copy(discountStartDay = 101, showRunDays = 100).validate().flip
        } yield assertTrue(error.asInstanceOf[ConfigError.InvalidConfig].violations.contains("discountStartDay <= showRunDays"))
      },
      test("fails when discountPercent out of range") {
        for {
          error <- validConfig.copy(discountPercent = 101).validate().flip
        } yield assertTrue(error.asInstanceOf[ConfigError.InvalidConfig].violations.contains("discountPercent in range 0-100"))
      }
    ),
    suite("config provider")(
      test("fails when inventoryFile is missing") {
        val provider = TypesafeConfigProvider.fromHoconString(
          """genres = [], discountStartDay = 81, showRunDays = 100, ticketsPerDay = 50, discountPercent = 20"""
        )
        for {
          error <- ZIO.withConfigProvider(provider)(ZIO.config[AppConfig]).exit
        } yield assert(error)(fails(hasMessage(containsString("Missing data at inventoryFile"))))
      },
      test("fails when ticketsPerDay is missing") {
        val provider = TypesafeConfigProvider.fromHoconString(
          """genres = [], discountStartDay = 81, showRunDays = 100, inventoryFile = "shows.csv", discountPercent = 20"""
        )
        for {
          error <- ZIO.withConfigProvider(provider)(ZIO.config[AppConfig]).exit
        } yield assert(error)(fails(hasMessage(containsString("Missing data at ticketsPerDay"))))
      },
      test("fails when discountPercent is missing") {
        val provider = TypesafeConfigProvider.fromHoconString(
          """genres = [], discountStartDay = 81, showRunDays = 100, inventoryFile = "shows.csv", ticketsPerDay = 50"""
        )
        for {
          error <- ZIO.withConfigProvider(provider)(ZIO.config[AppConfig]).exit
        } yield assert(error)(fails(hasMessage(containsString("Missing data at discountPercent"))))
      }
    )
  )
}
