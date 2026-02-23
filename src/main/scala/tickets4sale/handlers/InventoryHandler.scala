package tickets4sale.handlers

import zio.*
import zio.http.*
import zio.json.*
import java.time.LocalDate
import tickets4sale.InventoryService
import tickets4sale.models.{OrderRequest, OrderSuccess, OrderFailure}
import tickets4sale.codecs.JsonCodecs.given

object InventoryHandler {
  private def badRequest(message: String): Response =
    Response.text(message).status(Status.BadRequest)

  private def parseDate(str: String, fieldName: String = "date"): IO[Response, LocalDate] =
    ZIO.attempt(LocalDate.parse(str))
      .mapError(_ => badRequest(s"Invalid $fieldName format"))

  private def validateNotPast(date: LocalDate): IO[Response, Unit] =
    Clock.localDateTime.flatMap { now =>
      if date.isBefore(now.toLocalDate) then ZIO.fail(badRequest("Date cannot be in the past"))
      else ZIO.unit
    }

  private def parseJsonBody[A: JsonDecoder](request: Request): IO[Response, A] =
    for {
      body   <- request.body.asString.mapError(_ => badRequest("Failed to read body"))
      parsed <- ZIO.fromEither(body.fromJson[A]).mapError(err => badRequest(s"Invalid JSON: $err"))
    } yield parsed

  private def requirePositive(value: Int, fieldName: String): IO[Response, Unit] =
    if value > 0 then ZIO.unit
    else ZIO.fail(badRequest(s"$fieldName must be greater than 0"))

  def getInventory(dateStr: String): ZIO[InventoryService, Response, Response] =
    for {
      date <- parseDate(dateStr)
      _    <- validateNotPast(date)
      resp <- InventoryService.getInventory(date)
    } yield Response.json(resp.toJson)

  def postOrder(request: Request): ZIO[InventoryService, Response, Response] =
    for {
      orderReq <- parseJsonBody[OrderRequest](request)
      date     <- parseDate(orderReq.performanceDate, "performance_date")
      _        <- requirePositive(orderReq.tickets, "tickets")
      result   <- InventoryService.orderTickets(orderReq.show, date, orderReq.tickets)
    } yield result match
      case Right(success) => Response.json(success.toJson)
      case Left(failure)  => Response.json(failure.toJson)
}
