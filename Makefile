IMAGE_NAME ?= bond-pricing-engine:1.0.0
BUILD_IMAGE := maven@sha256:2fa8b35172589aafa259fe953f4829859169bb0516f28f2b5a027c7c52017bee
MAVEN_CACHE_VOLUME ?= bond-engine-m2-cache
MAX_SUBMISSION_WORDS := 800

DOCKER_MVNW := docker run --rm \
	-v "$(CURDIR):/workspace" \
	-v "$(MAVEN_CACHE_VOLUME):/root/.m2" \
	-w /workspace \
	$(BUILD_IMAGE) ./mvnw

.PHONY: run test bench serve verify wordcount docker-build clean

docker-build:
	docker build -t $(IMAGE_NAME) .

run: docker-build
	docker run --rm -v "$(CURDIR)/data/sample:/app/data/sample:ro" $(IMAGE_NAME) --spring.profiles.active=demo

test:
	$(DOCKER_MVNW) -B test

bench:
	$(DOCKER_MVNW) -q -B -Pbench test-compile
	docker run --rm \
		-v "$(CURDIR):/workspace" \
		-v "$(MAVEN_CACHE_VOLUME):/root/.m2" \
		-w /workspace \
		$(BUILD_IMAGE) \
		java -Xms512m -Xmx2g -cp "target/test-classes:target/classes:target/bench-lib/*" com.bondengine.bench.BenchmarkSuiteRunner docs/benchmarks.md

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
	$(DOCKER_MVNW) -B clean verify

clean:
	$(DOCKER_MVNW) -q clean
