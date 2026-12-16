# DSFR

We are building our own umd version of the DSFR

## Project Setup

Node.js 24.22.1+ or 26.13+ (required by vue-dsfr 9, `engines` of its package ; it also builds the previous versions).

```sh
npm install
```

### Compile and Minify for Production

```sh
npm run build-lib 
```

`build-lib` copies the UMD script (with its source map) and its css into vertigo-ui, in `static/3rdParty/dsfr/vue-dsfr@<version>/`, named by
the vue-dsfr version installed : `head.html` loads this folder (`vueDsfrVersion` param of `vu:head`, its default is the
current version).

### Three versions shipped

As for quasar, three versions of vue-dsfr are shipped : the default one and those of the two previous Vertigo
releases (8.21.0 of 4.5.0, 8.17.0 of 4.4.1), all built with the same Vertigo DSFR components. After a change of a
Vertigo DSFR component, rebuild the three, each one with its vue-dsfr version installed :

```sh
npm run build-lib
npm install --no-save @gouvminint/vue-dsfr@8.21.0
npm run build-lib
npm install --no-save @gouvminint/vue-dsfr@8.17.0
npm run build-lib
npm ci
```

`npm ci` puts back the default version of `package-lock.json`.

When vue-dsfr is upgraded : set the new default `vueDsfrVersion` in `head.html`, keep the folders of the versions of
the two previous Vertigo releases, delete the older ones, and compare the new version with the previous default with
`UiUpgradeComparisonTest` (`-Dvue-dsfr.candidate=<new>`).
