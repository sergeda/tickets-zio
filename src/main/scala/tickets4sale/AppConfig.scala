package tickets4sale

import zio.config.*
import zio.*
import zio.config.typesafe.TypesafeConfigProvider

sealed trait ConfigError extends Exception
object ConfigError {
  case class InvalidConfig(violations: List[String]) extends ConfigError {
    override def getMessage: String = s"Invalid AppConfig constraints: ${violations.mkString(", ")}"
  }
  case class ConfigParseError(message: String) extends ConfigError {
    override def getMessage: String = s"Configuration parse error: $message"
  }
}

case class GenreConfig(genre: String, price: BigDecimal)

case class AppConfig(
    genres: List[GenreConfig],
    discountStartDay: Int,
    showRunDays: Int,
    inventoryFile: String,
    ticketsPerDay: Int,
    discountPercent: Int
) {
  def validate(): IO[ConfigError, Unit] =
    val rules = List(
      (ticketsPerDay <= 0, "ticketsPerDay > 0"),
      (showRunDays <= 0, "showRunDays > 0"),
      (discountStartDay < 1, "discountStartDay >= 1"),
      (discountStartDay > showRunDays, "discountStartDay <= showRunDays"),
      (discountPercent < 0 || discountPercent > 100, "discountPercent in range 0-100")
    )
    val violations = rules.collect { case (true, msg) => msg }
    if violations.nonEmpty then
      ZIO.fail(ConfigError.InvalidConfig(violations))
    else
      ZIO.unit
}

object AppConfig {
  val layer: ZLayer[Any, ConfigError, AppConfig] =
    ZLayer.fromZIO {
      val provider = TypesafeConfigProvider.fromResourcePath()

      ZIO.withConfigProvider(provider)(ZIO.config[AppConfig])
        .mapError(e => ConfigError.ConfigParseError(e.getMessage))
        .tap(_.validate())
    }

  given genreConfig: Config[GenreConfig] =
    (Config.string("genre") zip Config.bigDecimal("price")).map(GenreConfig.apply)

  given Config[AppConfig] =
    (Config.listOf("genres", genreConfig)
      zip Config.int("discountStartDay")
      zip Config.int("showRunDays")
      zip Config.string("inventoryFile")
      zip Config.int("ticketsPerDay")
      zip Config.int("discountPercent")
    ).map { AppConfig.apply }
}
