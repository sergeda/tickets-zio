package tickets4sale

import zio.*
import zio.test.*
import zio.test.Assertion.*
import zio.http.*
import zio.json.*
import zio.json.ast.Json
import java.time.{LocalDate, ZoneOffset}
import tickets4sale.models.*
import tickets4sale.routes.Routes
import tickets4sale.TestFixtures.*

object InventoryRoutesSpec extends ZIOSpecDefault {

  /** Fixed "today" for all route tests: 2026-03-01 */
  private val testToday = LocalDate.parse("2026-03-01")

  private def setTestClock: UIO[Unit] =
    TestClock.setTime(testToday.atStartOfDay().toInstant(ZoneOffset.UTC))

  private def runGet(service: InventoryService, path: String): Task[Response] =
    Routes.all
      .runZIO(Request.get(URL.decode(path).toOption.get))
      .provide(ZLayer.succeed(service), Scope.default)

  private def bodyJson(response: Response): Task[Json] =
    response.body.asString.flatMap(s => ZIO.fromEither(s.fromJson[Json].left.map(new Exception(_))))

  private def assertJson(actual: Json, expected: String): TestResult =
    assertTrue(actual == expected.fromJson[Json].toOption.get)

  def spec = suite("InventoryRoutesSpec")(
    suite("GET /inventory endpoint")(
      test("returns correct JSON") {
        for {
          service  <- makeService(
                        List(
                          Show("Hamilton", LocalDate.parse("2026-02-01"), "Musicals"),
                          Show("1984", LocalDate.parse("2026-02-10"), "Drama")
                        )
                      )
          response <- runGet(service, "/inventory/2026-03-15")
          json     <- bodyJson(response)
        } yield assertTrue(response.status == Status.Ok) &&
          assertJson(json,
            """{
              |  "inventory": [
              |    {
              |      "genre": "Drama",
              |      "shows": [{ "title": "1984", "tickets_available": 50, "price": 40 }]
              |    },
              |    {
              |      "genre": "Musicals",
              |      "shows": [{ "title": "Hamilton", "tickets_available": 50, "price": 70 }]
              |    }
              |  ]
              |}""".stripMargin
          )
      },
      test("returns empty list when no shows available") {
        for {
          service  <- makeService(Nil)
          response <- runGet(service, "/inventory/2026-03-15")
          json     <- bodyJson(response)
        } yield assertTrue(response.status == Status.Ok) &&
          assertJson(json, """{"inventory":[]}""")
      },
      test("returns HTTP 400 for invalid date string") {
        for {
          service  <- makeService(Nil)
          response <- runGet(service, "/inventory/not-a-date")
        } yield assertTrue(response.status == Status.BadRequest)
      },
      test("returns HTTP 400 for past date") {
        for {
          service <- makeService(Nil)
          response <- runGet(service, "/inventory/2026-02-28") // day before testToday
          bodyStr  <- response.body.asString
        } yield assertTrue(
          response.status == Status.BadRequest,
          bodyStr == "Date cannot be in the past"
        )
      },
      test("returns HTTP 200 for today") {
        for {
          service  <- makeService(List(Show("Today's Show", LocalDate.parse("2026-01-01"), "Drama")))
          response <- runGet(service, "/inventory/2026-03-01") // exactly testToday
        } yield assertTrue(response.status == Status.Ok)
      },
      test("active show with ticketsPerDay = 0 still appears in response with price") {
        for {
          service  <- makeService(
                        List(Show("Zero Tickets Show", LocalDate.parse("2026-02-01"), "Drama")),
                        dummyConfig.copy(ticketsPerDay = 0)
                      )
          response <- runGet(service, "/inventory/2026-03-15")
          json     <- bodyJson(response)
        } yield assertTrue(response.status == Status.Ok) &&
          assertJson(json,
            """{
              |  "inventory": [
              |    {
              |      "genre": "Drama",
              |      "shows": [{ "title": "Zero Tickets Show", "tickets_available": 0, "price": 40 }]
              |    }
              |  ]
              |}""".stripMargin
          )
      }
    )
  ) @@ TestAspect.before(setTestClock)
}
