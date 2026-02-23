package tickets4sale

import zio.*
import zio.test.*
import zio.test.Assertion.*
import java.time.LocalDate
import java.nio.file.Files
import tickets4sale.models.*
import tickets4sale.TestFixtures.*

object InventoryServiceSpec extends ZIOSpecDefault {

  def createTempCsv(content: String): Task[String] = ZIO.attempt {
    val path = Files.createTempFile("test-shows", ".csv")
    Files.write(path, content.getBytes)
    path.toString
  }

  def buildService(config: AppConfig): IO[InventoryError, InventoryService] =
    ZIO.service[InventoryService].provide(ZLayer.succeed(config), InventoryService.live)

  def serviceFromCsv(csv: String): IO[InventoryError, InventoryService] =
    for {
      path    <- createTempCsv(csv).orDie
      service <- buildService(dummyConfig.copy(inventoryFile = path))
    } yield service

  def spec = suite("InventoryServiceSpec")(
    suite("CSV Parsing")(
      test("parses valid input correctly") {
        val csv =
          """Title,Opening day,Genre
            |The Phantom of the Opera,2026-01-01,Musicals
            |Hamilton,2026-02-01,Musicals
            |The Play That Goes Wrong,2026-03-01,Comedy""".stripMargin

        for {
          service <- serviceFromCsv(csv)
          resp    <- service.getInventory(LocalDate.parse("2026-01-10"))
        } yield assertTrue(
          resp.inventory.length == 1,
          resp.inventory.head.genre == "Musicals",
          resp.inventory.head.shows.length == 1,
          resp.inventory.head.shows.head.title == "The Phantom of the Opera"
        )
      },
      test("fails at startup when a CSV row is malformed") {
        val csv =
          """Title,Opening day,Genre
            |Valid Show,2026-01-01,Drama
            |Invalid Show,BadDate,Drama""".stripMargin

        for {
          error <- serviceFromCsv(csv).flip
        } yield assert(error)(isSubtype[InventoryError.CsvLoadFailed](anything))
      },
      test("handles empty inventory file") {
        for {
          service <- serviceFromCsv("Title,Opening day,Genre\n")
          resp    <- service.getInventory(LocalDate.parse("2026-01-10"))
        } yield assertTrue(resp.inventory.isEmpty)
      },
      test("fails with descriptive error when inventory file is missing") {
        for {
          error <- buildService(dummyConfig.copy(inventoryFile = "non-existent-file.csv")).flip
        } yield assert(error)(isSubtype[InventoryError.CsvFileNotFound](anything))
      },
      test("fails at startup when a CSV genre is not present in config") {
        val csv =
          """Title,Opening day,Genre
            |Mystery Show,2026-01-01,Mystery""".stripMargin

        for {
          error <- serviceFromCsv(csv).flip
        } yield assert(error)(isSubtype[InventoryError.UnknownGenre](anything))
      }
    ),
    suite("Inventory filtering and pricing")(
      test("excludes shows that haven't opened yet") {
        val shows = List(
          Show("Future Show", LocalDate.parse("2026-05-01"), "Drama"),
          Show("Current Show", LocalDate.parse("2026-01-01"), "Drama")
        )
        for {
          service <- makeService(shows)
          resp    <- service.getInventory(testDate)
        } yield assertTrue(resp.inventory.head.shows.map(_.title) == List("Current Show"))
      },
      test("boundary test: show is included when query date is exactly on opening day") {
        for {
          service <- makeService(List(Show("Opening Today", LocalDate.parse("2026-05-01"), "Drama")))
          resp    <- service.getInventory(LocalDate.parse("2026-05-01"))
        } yield assertTrue(resp.inventory.head.shows.map(_.title) == List("Opening Today"))
      },
      test("excludes shows past final performance date") {
        val shows = List(
          Show("Old Show", LocalDate.parse("2025-01-01"), "Drama"),
          Show("Current Show", LocalDate.parse("2025-12-01"), "Drama")
        )
        for {
          service <- makeService(shows)
          resp    <- service.getInventory(testDate)
        } yield assertTrue(resp.inventory.head.shows.map(_.title) == List("Current Show"))
      },
      test("boundary test: show is included when query date is exactly on final day") {
        for {
          service <- makeService(List(Show("Final Day Show", LocalDate.parse("2026-01-01"), "Drama")), dummyConfig.copy(showRunDays = 10))
          resp    <- service.getInventory(LocalDate.parse("2026-01-11"))
        } yield assertTrue(resp.inventory.head.shows.map(_.title) == List("Final Day Show"))
      },
      test("returns empty list when no shows match date") {
        for {
          service <- makeService(List(Show("Future Show", LocalDate.parse("2026-05-01"), "Drama")))
          resp    <- service.getInventory(LocalDate.parse("2026-01-01"))
        } yield assertTrue(resp.inventory.isEmpty)
      },
      test("full price when query date is one day before discountStartDay") {
        for {
          service <- makeService(List(Show("Drama Show", LocalDate.parse("2026-01-01"), "Drama")))
          resp    <- service.getInventory(LocalDate.parse("2026-03-21")) // day 80
        } yield assertTrue(resp.inventory.head.shows.head.price == BigDecimal(40))
      },
      test("discounted price when query date is exactly discountStartDay") {
        for {
          service <- makeService(List(Show("Drama Show", LocalDate.parse("2026-01-01"), "Drama")))
          resp    <- service.getInventory(LocalDate.parse("2026-03-22")) // day 81
        } yield assertTrue(resp.inventory.head.shows.head.price == BigDecimal(32)) // 40 * (1 - 0.2) = 32
      },
      test("discounted price is rounded to two decimal places") {
        val config = dummyConfig.copy(
          genres = List(GenreConfig("Drama", BigDecimal("70.50"))),
          discountPercent = 33
        )
        for {
          service <- makeService(List(Show("Drama Show", LocalDate.parse("2026-01-01"), "Drama")), config)
          resp    <- service.getInventory(LocalDate.parse("2026-03-22")) // day 81, discount applies
        } yield assertTrue(
          resp.inventory.head.shows.head.price == BigDecimal("47.24") // 70.50 * 0.67 = 47.235, rounded to 47.24
        )
      }
    ),
    suite("Ticket ordering")(
      test("successful order returns OrderSuccess with correct ticketsBought and decremented ticketsAvailable") {
        for {
          service <- makeService(List(testShow))
          result  <- service.orderTickets(testShow.title, testDate, 10)
        } yield assertTrue(
          result.isRight,
          result.toOption.get.ticketsBought == 10,
          result.toOption.get.ticketsAvailable == 40
        )
      },
      test("order exceeding available tickets returns OrderFailure with descriptive message") {
        for {
          service <- makeService(List(testShow))
          result  <- service.orderTickets(testShow.title, testDate, 60)
        } yield assertTrue(
          result.isLeft,
          result.swap.toOption.get.message.contains("Ordered 60 tickets, but only 50 are available")
        )
      },
      test("order for non-existent show fails") {
        for {
          service <- makeService(List(testShow))
          result  <- service.orderTickets("Non-existent Show", testDate, 10)
        } yield assertTrue(
          result.isLeft,
          result.swap.toOption.get.message.contains("not found")
        )
      },
      test("order for date outside show's run period fails") {
        for {
          service <- makeService(List(testShow))
          result  <- service.orderTickets(testShow.title, LocalDate.parse("2027-01-01"), 10)
        } yield assertTrue(
          result.isLeft,
          result.swap.toOption.get.message.contains("outside the show's run period")
        )
      },
      test("sequential orders accumulate correctly") {
        for {
          service   <- makeService(List(testShow))
          result1   <- service.orderTickets(testShow.title, testDate, 30)
          result2   <- service.orderTickets(testShow.title, testDate, 15)
          inventory <- service.getInventory(testDate)
        } yield assertTrue(
          result1.toOption.get.ticketsAvailable == 20,
          result2.toOption.get.ticketsAvailable == 5,
          inventory.inventory.head.shows.head.ticketsAvailable == 5
        )
      },
      test("concurrent orders cannot exceed capacity") {
        for {
          service <- makeService(List(testShow))
          // Fire 20 parallel orders of 10 tickets each = 200 total, but capacity is only 50
          results <- ZIO.foreachPar(1 to 20)(_ => service.orderTickets(testShow.title, testDate, 10))
          inventory <- service.getInventory(testDate)
          successfulOrders = results.count(_.isRight)
          failedOrders = results.count(_.isLeft)
          totalBought = results.collect { case Right(s) => s.ticketsBought }.sum
        } yield assertTrue(
          successfulOrders == 5, // Only 5 orders should succeed
          failedOrders == 15,
          totalBought == 50, // Total sold should be exactly capacity
          inventory.inventory.head.shows.head.ticketsAvailable == 0
        )
      }
    )
  )
}
