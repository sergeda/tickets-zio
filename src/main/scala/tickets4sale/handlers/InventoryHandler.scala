package tickets4sale.handlers

import zio.*
import zio.http.*
import zio.json.*
import java.time.LocalDate
import tickets4sale.InventoryService
import tickets4sale.codecs.JsonCodecs.given

object InventoryHandler {
  private def badRequest(message: String): Response =
    Response.text(message).status(Status.BadRequest)

  private def parseDate(str: String): IO[Response, LocalDate] =
    ZIO.attempt(LocalDate.parse(str))
      .mapError(_ => badRequest("Invalid date format"))

  private def validateNotPast(date: LocalDate): IO[Response, Unit] =
    Clock.localDateTime.flatMap { now =>
      if date.isBefore(now.toLocalDate) then ZIO.fail(badRequest("Date cannot be in the past"))
      else ZIO.unit
    }

  def getInventory(dateStr: String): ZIO[InventoryService, Response, Response] =
    for {
      date <- parseDate(dateStr)
      _    <- validateNotPast(date)
      resp <- InventoryService.getInventory(date)
    } yield Response.json(resp.toJson)
}
