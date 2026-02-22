ThisBuild / scalaVersion := "3.8.1"
ThisBuild / version      := "0.1.0-SNAPSHOT"

val zioVersion       = "2.1.24"
val zioHttpVersion   = "3.8.1"
val zioConfigVersion = "4.0.6"
val zioJsonVersion   = "0.7.44"

lazy val root = (project in file("."))
  .settings(
    name := "tickets4sale",
    fork := true,
    libraryDependencies ++= Seq(
      "dev.zio" %% "zio-http"            % zioHttpVersion,
      "dev.zio" %% "zio"                 % zioVersion,
      "dev.zio" %% "zio-concurrent"      % zioVersion,
      "dev.zio" %% "zio-config"          % zioConfigVersion,
      "dev.zio" %% "zio-config-typesafe" % zioConfigVersion,
      "dev.zio" %% "zio-json"            % zioJsonVersion,
      "dev.zio" %% "zio-test"            % zioVersion % Test,
      "dev.zio" %% "zio-test-sbt"        % zioVersion % Test
    ),
    testFrameworks += new TestFramework("zio.test.sbt.ZTestFramework")
  )
