package tickets4sale.routes

import zio.http.{Routes => HttpRoutes, *}
import tickets4sale.InventoryService
import tickets4sale.handlers.InventoryHandler

object Routes {

  val all: HttpRoutes[InventoryService, Response] =
    HttpRoutes(
      Method.GET / "inventory" / string("date") -> handler { (dateStr: String, _: Request) =>
        InventoryHandler.getInventory(dateStr)
      },
      Method.POST / "inventory" / "order" -> handler { (request: Request) =>
        InventoryHandler.postOrder(request)
      }
    )
}
