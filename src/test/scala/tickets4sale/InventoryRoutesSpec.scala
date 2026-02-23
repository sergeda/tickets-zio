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

  private val testShowForRoutes = Show("Test Show", LocalDate.parse("2026-02-01"), "Drama")

  private def setTestClock: UIO[Unit] =
    TestClock.setTime(testToday.atStartOfDay().toInstant(ZoneOffset.UTC))

  private def runGet(service: InventoryService, path: String): Task[Response] =
    Routes.all
      .runZIO(Request.get(URL.decode(path).toOption.get))
      .provide(ZLayer.succeed(service), Scope.default)

  private def runPost(service: InventoryService, path: String, body: String): Task[Response] =
    Routes.all
      .runZIO(Request.post(URL.decode(path).toOption.get, Body.fromString(body)))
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
          service  <- makeService(Nil)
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
    ),
    suite("POST /inventory/order endpoint")(
      test("valid order returns 200 and correct JSON structure") {
        for {
          service  <- makeService(List(testShowForRoutes))
          response <- runPost(service, "/inventory/order", """{"show":"Test Show","performance_date":"2026-03-01","tickets":10}""")
          json     <- bodyJson(response)
        } yield assertTrue(response.status == Status.Ok) &&
          assertJson(json,
            """{
              |  "status": "success",
              |  "show": "Test Show",
              |  "performance_date": "2026-03-01",
              |  "tickets_bought": 10,
              |  "tickets_available": 40
              |}""".stripMargin
          )
      },
      test("malformed JSON returns 400") {
        for {
          service  <- makeService(Nil)
          response <- runPost(service, "/inventory/order", "invalid json")
          bodyStr  <- response.body.asString
        } yield assertTrue(
          response.status == Status.BadRequest,
          bodyStr.contains("Invalid JSON")
        )
      },
      test("invalid date format returns 400") {
        for {
          service  <- makeService(Nil)
          response <- runPost(service, "/inventory/order", """{"show":"Test","performance_date":"bad-date","tickets":10}""")
          bodyStr  <- response.body.asString
        } yield assertTrue(
          response.status == Status.BadRequest,
          bodyStr == "Invalid performance_date format"
        )
      },
      test("tickets <= 0 returns 400") {
        for {
          service  <- makeService(Nil)
          response <- runPost(service, "/inventory/order", """{"show":"Test","performance_date":"2026-03-01","tickets":0}""")
          bodyStr  <- response.body.asString
        } yield assertTrue(
          response.status == Status.BadRequest,
          bodyStr == "tickets must be greater than 0"
        )
      },
      test("after successful order, GET reflects reduced ticketsAvailable") {
        for {
          service       <- makeService(List(testShowForRoutes))
          orderResponse <- runPost(service, "/inventory/order", """{"show":"Test Show","performance_date":"2026-03-01","tickets":20}""")
          orderJson     <- bodyJson(orderResponse)
          getResponse   <- runGet(service, "/inventory/2026-03-01")
          getJson       <- bodyJson(getResponse)
        } yield assertTrue(orderResponse.status == Status.Ok, getResponse.status == Status.Ok) &&
          assertJson(orderJson,
            """{
              |  "status": "success",
              |  "show": "Test Show",
              |  "performance_date": "2026-03-01",
              |  "tickets_bought": 20,
              |  "tickets_available": 30
              |}""".stripMargin
          ) &&
          assertJson(getJson,
            """{
              |  "inventory": [
              |    {
              |      "genre": "Drama",
              |      "shows": [{ "title": "Test Show", "tickets_available": 30, "price": 40 }]
              |    }
              |  ]
              |}""".stripMargin
          )
      },
      test("order exceeding capacity returns failure JSON structure") {
        for {
          service  <- makeService(List(testShowForRoutes))
          response <- runPost(service, "/inventory/order", """{"show":"Test Show","performance_date":"2026-03-01","tickets":60}""")
          json     <- bodyJson(response)
        } yield assertTrue(response.status == Status.Ok) &&
          assertJson(json,
            """{
              |  "status": "failure",
              |  "show": "Test Show",
              |  "performance_date": "2026-03-01",
              |  "message": "Ordered 60 tickets, but only 50 are available"
              |}""".stripMargin
          )
      }
    )
  ) @@ TestAspect.before(setTestClock)
}
