package tickets4sale

import zio.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.io.FileNotFoundException
import scala.io.Source
import tickets4sale.models.*

sealed trait InventoryError extends Exception
object InventoryError {
  /** Genres found in the CSV that have no matching entry in the genres config. */
  case class UnknownGenre(genres: List[String]) extends InventoryError {
    override def getMessage: String = s"Missing price configuration for genres: ${genres.mkString(", ")}"
  }
  case class CsvFileNotFound(path: String) extends InventoryError {
    override def getMessage: String = s"Required inventory file not found at path: $path"
  }
  case class CsvLoadFailed(cause: String) extends InventoryError {
    override def getMessage: String = s"Failed to load inventory: $cause"
  }
}

trait InventoryService {
  def getInventory(date: LocalDate): UIO[InventoryResponse]
}

object InventoryService {
  def getInventory(date: LocalDate): ZIO[InventoryService, Nothing, InventoryResponse] =
    ZIO.serviceWithZIO[InventoryService](_.getInventory(date))

  /** Loads CSV inventory, validates all genres against config, and builds the service. */
  val live: ZLayer[AppConfig, InventoryError, InventoryService] =
    ZLayer.fromZIO(
      for
        config  <- ZIO.service[AppConfig]
        shows   <- loadShows(config.inventoryFile)
        _       <- validateGenres(shows, config)
        service <- fromShows(shows, config)
      yield service
    )

  /** Builds an in-memory inventory service from already-loaded shows. */
  private[tickets4sale] def fromShows(shows: List[Show], config: AppConfig): UIO[InventoryService] =
    ZIO.succeed {
      val showsMap = shows.groupBy(_.genre).map { case (genre, gs) =>
        genre -> gs.map(prepareShow(_, config))
      }
      new InventoryServiceLive(showsMap, config.ticketsPerDay)
    }

  private def prepareShow(show: Show, config: AppConfig): PreparedShow =
    val basePrice       = config.genres.find(_.genre == show.genre).map(_.price).getOrElse(BigDecimal(0))
    val discountedPrice = (basePrice * (1 - BigDecimal(config.discountPercent) / 100))
      .setScale(2, BigDecimal.RoundingMode.HALF_UP)
    PreparedShow(
      title            = show.title,
      openingDay       = show.openingDay,
      finalDay         = show.openingDay.plusDays(config.showRunDays.toLong),
      discountDate     = show.openingDay.plusDays(config.discountStartDay.toLong - 1L),
      basePrice        = basePrice,
      discountedPrice  = discountedPrice
    )

  private def validateGenres(shows: List[Show], config: AppConfig): IO[InventoryError, Unit] = {
      val configGenres = config.genres.map(_.genre).toSet
      val missingGenres = shows.map(_.genre).distinct.filterNot(configGenres.contains)
      if missingGenres.nonEmpty then
        ZIO.fail(InventoryError.UnknownGenre(missingGenres))
      else
        ZIO.unit
    }

  private def loadShows(path: String): IO[InventoryError, List[Show]] =
    for {
      lines <- readLines(path)
      shows <- ZIO.foreach(lines.drop(1))(parseLine)
    } yield shows

  private def readLines(path: String): IO[InventoryError, List[String]] =
    ZIO.scoped {
      ZIO.fromAutoCloseable(ZIO.attempt(Source.fromFile(path)))
        .map(_.getLines().toList)
    }.mapError {
      case e: FileNotFoundException => InventoryError.CsvFileNotFound(path)
      case e => InventoryError.CsvLoadFailed(e.getMessage)
    }

  private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

  private def parseLine(line: String): IO[InventoryError, Show] =
    line.split(",").map(_.trim) match {
      case Array(title, dateStr, genre) =>
        ZIO.attempt(Show(title, LocalDate.parse(dateStr, dateFormatter), genre))
          .mapError(e => InventoryError.CsvLoadFailed(s"Invalid date in line '$line': ${e.getMessage}"))
      case _ =>
        ZIO.fail(InventoryError.CsvLoadFailed(s"Expected 3 columns (title, date, genre) but got: '$line'"))
    }
}

/** In-memory implementation backed by shows loaded from CSV at startup. */
class InventoryServiceLive(
  showsByGenre: Map[String, List[PreparedShow]],
  defaultTicketsAvailable: Int
) extends InventoryService {
  override def getInventory(date: LocalDate): UIO[InventoryResponse] =
    ZIO.succeed {
      val isRunningOn: PreparedShow => Boolean =
        s => !date.isBefore(s.openingDay) && !date.isAfter(s.finalDay)

      val priceOn: PreparedShow => BigDecimal =
        s => if !date.isBefore(s.discountDate) then s.discountedPrice else s.basePrice

      val groups = showsByGenre.flatMap { case (genre, shows) =>
        val available = shows.collect {
          case s if isRunningOn(s) =>
            ShowEntry(s.title, defaultTicketsAvailable, priceOn(s))
        }
        Option.when(available.nonEmpty)(GenreGroup(genre, available.toList))
      }
      InventoryResponse(groups.toList.sortBy(_.genre))
    }
}
