// Run before a hosting deploy: the web app reads the same built-in word list as the apps.
require('node:fs').copyFileSync(`${__dirname}/../spec/wordlists/default.csv`, `${__dirname}/web/words.csv`);
