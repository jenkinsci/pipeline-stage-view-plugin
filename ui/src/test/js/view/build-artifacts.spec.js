/* jslint node: true */
/* global describe, it, expect */

"use strict";

describe("view/build-artifacts-spec", function () {
    var helper;

    beforeEach(() => {
        helper = require('../helper');
    })

    afterEach(() => {
        jest.resetModules();
        jest.resetAllMocks();
    })

    it("- lists the artifacts of a run", function (done) {
        helper.testWithJQuery('<div></div>', function ($) {
            var templates = require('../../../main/js/view/templates');

            var viewFrag = templates.apply('build-artifacts', [
                {name: 'hello1.txt', url: '/jenkins/job/p/1/artifact/hello1.txt', size: 6},
                {name: 'hello2.txt', url: '/jenkins/job/p/1/artifact/hello2.txt', size: 6}
            ]);

            expect(viewFrag.text()).toContain('Produced the following 2 artifact(s):');
            expect(viewFrag.find('.artifact').length).toEqual(2);

            done();
        });
    });

    it("- says so when a run has no artifacts", function (done) {
        // The artifacts link is offered for every run when a non-standard artifact manager
        // is in use (checking would be expensive), so the popup can be opened on a run
        // that did not archive anything.
        helper.testWithJQuery('<div></div>', function ($) {
            var templates = require('../../../main/js/view/templates');

            var viewFrag = templates.apply('build-artifacts', []);

            expect(viewFrag.text()).not.toContain('0 artifact(s)');
            expect(viewFrag.text()).toContain('No artifacts');
            expect(viewFrag.find('.artifact').length).toEqual(0);

            done();
        });
    });

});
