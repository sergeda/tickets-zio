package tickets4sale

import zio.*
import zio.http.*
import tickets4sale.routes.Routes

object Main extends ZIOAppDefault {

  override def run: ZIO[Any, Throwable, Unit] =
    (for
      _ <- Server.serve(Routes.all)
    yield ()).provide(Server.default, AppConfig.layer, InventoryService.live)
}
