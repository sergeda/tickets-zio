package tickets4sale

import zio.*
import java.time.LocalDate
import tickets4sale.models.*

object TestFixtures {

  val dummyConfig: AppConfig = AppConfig(
    genres = List(
      GenreConfig("Musicals", BigDecimal(70)),
      GenreConfig("Comedy", BigDecimal(50)),
      GenreConfig("Drama", BigDecimal(40))
    ),
    discountStartDay = 81,
    showRunDays = 100,
    inventoryFile = "test-shows.csv",
    ticketsPerDay = 50,
    discountPercent = 20
  )

  val testShow: Show = Show("Test Show", LocalDate.parse("2026-01-01"), "Drama")
  val testDate: LocalDate = LocalDate.parse("2026-02-01")

  def makeService(shows: List[Show], config: AppConfig = dummyConfig): UIO[InventoryService] =
    InventoryService.fromShows(shows, config)
}
