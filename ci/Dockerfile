# The test machine as a container image: Ubuntu plus everything the release tests need.
FROM ubuntu:24.04
RUN apt-get update && apt-get install -y openjdk-21-jre-headless dpkg-dev golang-go qemu-user-static \
    python3-pytest python3-venv python3-dev gcc postgresql-client perl curl
RUN python3 -m venv --system-site-packages /opt/salt && /opt/salt/bin/pip install salt \
    && ln -s /opt/salt/bin/salt-call /usr/local/bin/salt-call
