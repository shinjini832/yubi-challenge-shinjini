IMAGE_NAME ?= bond-pricing-engine:1.0.0
MAVEN_VERSION_GUARD ?=
MAX_SUBMISSION_WORDS := 800

ifeq ($(OS),Windows_NT)
	MVNW := mvnw.cmd
	CP_SEP := ;
	NULL_DEV := nul
else
	MVNW := ./mvnw
	CP_SEP := :
	NULL_DEV := /dev/null
endif

.PHONY: run test bench serve verify wordcount docker-build clean

docker-build:
	docker build -t $(IMAGE_NAME) .

run: docker-build
	docker run --rm -v "$(CURDIR)/data/sample:/app/data/sample:ro" $(IMAGE_NAME) --spring.profiles.active=demo

test:
	$(MVNW) -B test

bench:
	$(MVNW) -q -B -Pbench test-compile
	java -Xms512m -Xmx2g -cp "target/test-classes$(CP_SEP)target/classes$(CP_SEP)target/bench-lib/*" com.bondengine.bench.BenchmarkSuiteRunner docs/benchmarks.md

serve: docker-build
	docker run --rm -p 8080:8080 $(IMAGE_NAME) --spring.profiles.active=default

wordcount:
	@count=$$(wc -w < SUBMISSION.md | tr -d '[:space:]'); \
	echo "SUBMISSION.md word count: $$count / $(MAX_SUBMISSION_WORDS)"; \
	if [ "$$count" -gt "$(MAX_SUBMISSION_WORDS)" ]; then \
		echo "ERROR: SUBMISSION.md exceeds $(MAX_SUBMISSION_WORDS) words (got $$count)" >&2; \
		exit 1; \
	fi

verify: wordcount
	$(MVNW) -B clean verify

clean:
	$(MVNW) -q clean
