SHELL := /bin/sh
.PHONY: test run sql bench clean compile
MAIN := $(shell find src/main/java -name '*.java')
TEST := $(shell find src/test/java -name '*.java')

compile:
	mkdir -p build/classes
	javac --release 17 -d build/classes $(MAIN) $(TEST)

test: compile
	java -cp build/classes dev.srikar.minidb.MiniDbTest
	java -cp build/classes dev.srikar.minidb.RelationalTest

run: compile
	java -cp build/classes dev.srikar.minidb.MiniDbCli build/minidb.wal

clean:
	rm -rf build

sql: compile
	java -cp build/classes dev.srikar.minidb.SqlCli build/relational.db

bench: compile
	java -cp build/classes dev.srikar.minidb.Benchmark
