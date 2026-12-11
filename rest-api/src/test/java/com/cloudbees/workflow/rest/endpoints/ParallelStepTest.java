/*
 * The MIT License
 *
 * Copyright (c) 2013-2016, CloudBees, Inc.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */
package com.cloudbees.workflow.rest.endpoints;

import com.cloudbees.workflow.rest.external.RunExt;
import com.cloudbees.workflow.rest.external.StageNodeExt;
import com.cloudbees.workflow.rest.external.StatusExt;
import com.cloudbees.workflow.util.JSONReadWrite;
import hudson.AbortException;
import hudson.model.Result;
import hudson.model.queue.QueueTaskFuture;
import org.htmlunit.Page;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.cps.CpsFlowExecution;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.jenkinsci.plugins.workflow.test.steps.SemaphoreStep;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;

/**
 * @author <a href="mailto:tom.fennelly@gmail.com">tom.fennelly@gmail.com</a>
 */
public class ParallelStepTest {

    @Rule
    public JenkinsRule jenkinsRule = new JenkinsRule();

    @Test
    public void test_success_flow() throws Exception {
        WorkflowJob job = jenkinsRule.jenkins.createProject(WorkflowJob.class, "Noddy Job");

        String script = "node {" +
                "  stage ('Stage 1') {" +
                "  parallel( " +
                "       a: { " +
                "           echo('echo a'); " + // ID=10
                "       }, " +
                "       b: { " +
                "           echo('echo b'); " + // ID=12
                "       } " +
                "  )};" +
                "  stage ('Stage 2') {" +
                "  echo('done..')}" +
                "}";

        // System.out.println(script);
        job.setDefinition(new CpsFlowDefinition(script, true));

        QueueTaskFuture<WorkflowRun> build = job.scheduleBuild2(0);
        build.waitForStart();
        jenkinsRule.assertBuildStatusSuccess(build);

        JenkinsRule.WebClient webClient = jenkinsRule.createWebClient();

        String jobRunsUrl = job.getUrl() + "wfapi/runs/";
        Page runsPage = webClient.goTo(jobRunsUrl, "application/json");
        String jsonResponse = runsPage.getWebResponse().getContentAsString();

        // System.out.println(jsonResponse);
        JSONReadWrite jsonReadWrite = new JSONReadWrite();
        RunExt[] workflowRuns = jsonReadWrite.fromString(jsonResponse, RunExt[].class);

        // Check the run response... should be 2 stages
        Assert.assertEquals(1, workflowRuns.length);
        Assert.assertEquals(2, workflowRuns[0].getStages().size());
        Assert.assertEquals("Stage 1", workflowRuns[0].getStages().get(0).getName());
        Assert.assertEquals("Stage 2", workflowRuns[0].getStages().get(1).getName());

        Assert.assertEquals("/jenkins/job/Noddy%20Job/1/execution/node/6/wfapi/describe", workflowRuns[0].getStages().get(0).get_links().self.href);
        Assert.assertEquals("/jenkins/job/Noddy%20Job/1/execution/node/19/wfapi/describe", workflowRuns[0].getStages().get(1).get_links().self.href);

        Page stageDescription = webClient.goTo("job/Noddy%20Job/1/execution/node/6/wfapi/describe", "application/json");
        jsonResponse = stageDescription.getWebResponse().getContentAsString();

        StageNodeExt stage1Desc = jsonReadWrite.fromString(jsonResponse, StageNodeExt.class);
        Assert.assertEquals(2, stage1Desc.getStageFlowNodes().size());
        Assert.assertEquals("11", stage1Desc.getStageFlowNodes().get(0).getId());
        Assert.assertEquals("Print Message", stage1Desc.getStageFlowNodes().get(0).getName());
        Assert.assertEquals("13", stage1Desc.getStageFlowNodes().get(1).getId());
        Assert.assertEquals("Print Message", stage1Desc.getStageFlowNodes().get(1).getName());

        stageDescription = webClient.goTo("job/Noddy%20Job/1/execution/node/19/wfapi/describe", "application/json");
        jsonResponse = stageDescription.getWebResponse().getContentAsString();

        StageNodeExt stage2Desc = jsonReadWrite.fromString(jsonResponse, StageNodeExt.class);
        Assert.assertEquals(1, stage2Desc.getStageFlowNodes().size());
        Assert.assertEquals("20", stage2Desc.getStageFlowNodes().get(0).getId());
        Assert.assertEquals("Print Message", stage2Desc.getStageFlowNodes().get(0).getName());
    }

    @Test
    public void test_stages_order() throws Exception {
        JenkinsRule.WebClient webClient = jenkinsRule.createWebClient();

        WorkflowJob job = jenkinsRule.jenkins.createProject(WorkflowJob.class, "Not A Sequential Job");
        String jobRunsUrl = job.getUrl() + "wfapi/runs/";

        String script = "node() {" +
                "  stage('SerialStartStage') {" +
                "    echo('SerialStartStage');" +
                "  };" +
                "  Map<String, Closure> parallelStages = [:];" +
                "  for (int i = 1; i <= 3; i++) {" +
                "    String stageName = 'ParallelStage' + i;" +
                "    parallelStages[stageName] = {" +
                "      stage(stageName) {" +
                "        int time = 1 + (i%2);" +
                "        echo(stageName + ':' + time);" +
                "        sleep(time);" + // ParallelStage2 will end before 1 and 3, it should not change the order 1, 2, 3 enforced by com.cloudbees.workflow.rest.external.RunExt#compareStageNodeExt in com.cloudbees.workflow.rest.external.RunExt#createNew
                "      };" +
                "    };" +
                "  };" +
                "  parallel parallelStages;" +
                "  stage('SerialEndStage') {" +
                "    echo('SerialEndStage');" +
                "  };" +
                "};";
        job.setDefinition(new CpsFlowDefinition(script, true));

        QueueTaskFuture<WorkflowRun> build = job.scheduleBuild2(0);
        build.waitForStart();

        // Test while running
        RunExt runExt = getRunExt(jobRunsUrl);
        Assert.assertEquals(StatusExt.IN_PROGRESS, runExt.getStatus());
        while (runExt.getStages().size() < 4) {
            runExt = getRunExt(jobRunsUrl);
        }

        Assert.assertEquals("SerialStartStage", runExt.getStages().get(0).getName());
        Assert.assertEquals("ParallelStage1", runExt.getStages().get(1).getName());
        Assert.assertEquals("ParallelStage2", runExt.getStages().get(2).getName());
        Assert.assertEquals("ParallelStage3", runExt.getStages().get(3).getName());

        jenkinsRule.assertBuildStatusSuccess(build);

        // Test when completed
        runExt = getRunExt(jobRunsUrl);
        Assert.assertEquals(StatusExt.SUCCESS, runExt.getStatus());
        Assert.assertEquals(5, runExt.getStages().size());
        Assert.assertEquals("SerialStartStage", runExt.getStages().get(0).getName());
        Assert.assertEquals("ParallelStage1", runExt.getStages().get(1).getName());
        Assert.assertEquals("ParallelStage2", runExt.getStages().get(2).getName());
        Assert.assertEquals("ParallelStage3", runExt.getStages().get(3).getName());
        Assert.assertEquals("SerialEndStage", runExt.getStages().get(4).getName());
    }

    @Test
    public void runningStageOutlivesCompletedParallelBranch() throws Exception {
        WorkflowRun run = startParallelStage();
        String jobRunsUrl = run.getParent().getUrl() + "wfapi/runs/";

        StageNodeExt waiting = getRunExt(jobRunsUrl).getStages().get(0);
        Assert.assertEquals("Deploy", waiting.getName());
        Assert.assertEquals(StatusExt.IN_PROGRESS, waiting.getStatus());
        Thread.sleep(100);
        StageNodeExt stillWaiting = getRunExt(jobRunsUrl).getStages().get(0);
        Assert.assertEquals(StatusExt.IN_PROGRESS, stillWaiting.getStatus());
        Assert.assertTrue(stillWaiting.getDurationMillis() > waiting.getDurationMillis());

        SemaphoreStep.success("web-api/1", null);
        SemaphoreStep.waitForStart("frontend/1", run);
        Assert.assertEquals(StatusExt.IN_PROGRESS, getRunExt(jobRunsUrl).getStages().get(0).getStatus());

        SemaphoreStep.success("frontend/1", null);
        jenkinsRule.assertBuildStatusSuccess(jenkinsRule.waitForCompletion(run));
        StageNodeExt finished = getRunExt(jobRunsUrl).getStages().get(0);
        Assert.assertEquals(StatusExt.SUCCESS, finished.getStatus());
        Assert.assertTrue(finished.getDurationMillis() >= stillWaiting.getDurationMillis());
    }

    @Test
    public void nestedParallelFailureFailsStage() throws Exception {
        WorkflowRun run = startParallelStage();
        SemaphoreStep.success("web-api/1", null);
        SemaphoreStep.waitForStart("frontend/1", run);
        SemaphoreStep.failure("frontend/1", new AbortException("Frontend failed"));

        jenkinsRule.assertBuildStatus(Result.FAILURE, jenkinsRule.waitForCompletion(run));
        RunExt result = getRunExt(run.getParent().getUrl() + "wfapi/runs/");
        Assert.assertEquals(StatusExt.FAILED, result.getStages().get(0).getStatus());
    }

    private WorkflowRun startParallelStage() throws Exception {
        WorkflowJob job = jenkinsRule.jenkins.createProject(WorkflowJob.class, "Parallel deployment");
        job.setDefinition(new CpsFlowDefinition("""
                stage('Deploy') {
                    parallel(
                        webApi: {
                            semaphore 'web-api'
                            parallel(frontend: { semaphore 'frontend' }, admin: { echo 'Admin deployed' })
                        },
                        scheduledJobs: { semaphore 'scheduled-jobs' }
                    )
                }
                """, true));

        WorkflowRun run = job.scheduleBuild2(0).waitForStart();
        SemaphoreStep.waitForStart("web-api/1", run);
        SemaphoreStep.waitForStart("scheduled-jobs/1", run);
        SemaphoreStep.success("scheduled-jobs/1", null);
        ((CpsFlowExecution) run.getExecution()).waitForSuspension();
        return run;
    }

    private RunExt getRunExt(String jobRunsUrl) throws Exception {
        JenkinsRule.WebClient webClient = jenkinsRule.createWebClient();
        String jsonResponse = webClient.goTo(jobRunsUrl, "application/json").getWebResponse().getContentAsString();
        RunExt[] runExts = new JSONReadWrite().fromString(jsonResponse, RunExt[].class);

        Assert.assertEquals(1, runExts.length);
        return runExts[0];
    }
}
