#!/usr/bin/env bash
# Start a throwaway Jenkins on this machine and run release/Jenkinsfile in it.
# For a disposable CI runner only: it installs system packages through the pipeline.
set -euo pipefail
repo=$(pwd)
export JENKINS_HOME=$(mktemp -d)
work=$(mktemp -d)
# sudo resets PATH, so the pipeline's sudo steps need the tools in a standard place
for t in mvn go java; do sudo ln -sf "$(command -v $t)" /usr/local/bin/$t; done
curl -fsSL -o "$work/jenkins.war" https://get.jenkins.io/war-stable/latest/jenkins.war
curl -fsSL -o "$work/plugins.jar" https://github.com/jenkinsci/plugin-installation-manager-tool/releases/download/2.13.2/jenkins-plugin-manager-2.13.2.jar
java -jar "$work/plugins.jar" --war "$work/jenkins.war" -d "$JENKINS_HOME/plugins" --plugins workflow-aggregator git >/dev/null
mkdir -p "$JENKINS_HOME/init.groovy.d"
cat > "$JENKINS_HOME/init.groovy.d/job.groovy" <<G
import jenkins.model.Jenkins
import hudson.plugins.git.*
import org.jenkinsci.plugins.workflow.job.WorkflowJob
import org.jenkinsci.plugins.workflow.cps.CpsScmFlowDefinition
def j = Jenkins.get()
j.labelString = 'ordermesh-test'
def scm = new GitSCM([new UserRemoteConfig('file://$repo', null, null, null)], [new BranchSpec('*/*')], null, null, [])
def job = j.createProject(WorkflowJob, 'release')
job.definition = new CpsScmFlowDefinition(scm, 'release/Jenkinsfile')
job.scheduleBuild2(0)
G
java -Djenkins.install.runSetupWizard=false -Dhudson.plugins.git.GitSCM.ALLOW_LOCAL_CHECKOUT=true \
  -jar "$work/jenkins.war" --httpListenAddress=127.0.0.1 --httpPort=8099 > "$work/jenkins.out" 2>&1 &
pid=$!
trap 'kill $pid 2>/dev/null || true' EXIT
log="$JENKINS_HOME/jobs/release/builds/1/log"
for _ in $(seq 180); do
  grep -q '^Finished: ' "$log" 2>/dev/null && break
  sleep 10
done
cat "$log" || { tail -50 "$work/jenkins.out"; exit 1; }
if grep -q '^Finished: SUCCESS' "$log"; then
  echo "::notice::Jenkins build SUCCESS. $(grep -E '[0-9]+ passed' "$log" | tail -1)"
else
  { grep -E '^(ERROR|FAILED|E )|error:|^Finished' "$log" || tail -5 "$work/jenkins.out"; } | tail -8 | while read -r l; do echo "::error::$l"; done
  exit 1
fi
