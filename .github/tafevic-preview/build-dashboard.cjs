const { createRequire } = require('node:module');
const { resolve } = require('node:path');

const requireClient = createRequire(resolve('package.json'));
const webpack = requireClient('webpack');
const config = requireClient('./webpack.config.js')({
  NODE_ENV: 'production',
  BUILD_NUMBER: process.env.PREVIEW_BUILD_ID
});

config.plugins = config.plugins.filter(plugin => !plugin.constructor.name.startsWith('Bugsnag'));

webpack(config, (error, stats) => {
  if (error) {
    console.error(error);
    process.exitCode = 1;
    return;
  }
  console.log(stats.toString({ colors: false, assets: false, modules: false }));
  if (stats.hasErrors()) process.exitCode = 1;
});
