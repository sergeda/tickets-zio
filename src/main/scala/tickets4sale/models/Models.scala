package tickets4sale.models

import java.time.LocalDate
import zio.json.jsonField

case class Show(title: String, openingDay: LocalDate, genre: String)
case class PreparedShow(
  title: String,
  openingDay: LocalDate,
  finalDay: LocalDate,
  discountDate: LocalDate,
  basePrice: BigDecimal,
  discountedPrice: BigDecimal
)
case class ShowEntry(title: String, @jsonField("tickets_available") ticketsAvailable: Int, price: BigDecimal)
case class GenreGroup(genre: String, shows: List[ShowEntry])
case class InventoryResponse(inventory: List[GenreGroup])
