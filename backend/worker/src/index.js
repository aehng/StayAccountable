import { run } from './run.js';

export default {
  async scheduled(controller, env, context) {
    context.waitUntil(run(env));
  },
};
