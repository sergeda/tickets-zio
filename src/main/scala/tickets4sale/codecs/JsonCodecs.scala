package tickets4sale.codecs

import zio.json.*
import tickets4sale.models.*

object JsonCodecs {
  given JsonEncoder[ShowEntry] = DeriveJsonEncoder.gen[ShowEntry]
  given JsonEncoder[GenreGroup] = DeriveJsonEncoder.gen[GenreGroup]
  given JsonEncoder[InventoryResponse] = DeriveJsonEncoder.gen[InventoryResponse]
}
