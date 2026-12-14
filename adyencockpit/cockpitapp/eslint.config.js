// @ts-check
const eslint = require("@eslint/js");
const { defineConfig } = require("eslint/config");
const tseslint = require("typescript-eslint");
const angular = require("angular-eslint");

module.exports = defineConfig([
  {
    ignores: ["dist/**", ".angular/**", "node_modules/**", "dev-mock/**", "proxy.*.mjs"],
  },
  {
    files: ["**/*.ts"],
    extends: [
      eslint.configs.recommended,
      tseslint.configs.recommended,
      tseslint.configs.stylistic,
      angular.configs.tsRecommended,
    ],
    processor: angular.processInlineTemplates,
    rules: {
      // A leading underscore marks a deliberately unused binding (e.g. omitting a key by destructuring).
      "@typescript-eslint/no-unused-vars": [
        "error",
        {
          argsIgnorePattern: "^_",
          varsIgnorePattern: "^_",
          destructuredArrayIgnorePattern: "^_",
          ignoreRestSiblings: true,
        },
      ],
      "@angular-eslint/directive-selector": [
        "error",
        {
          type: "attribute",
          prefix: ["adyen", "b"],
          style: "camelCase",
        },
      ],
      "@angular-eslint/component-selector": [
        "error",
        {
          type: "element",
          // "adyen" for app components, "b" for the Bento-style design-system components in src/app/bento.
          prefix: ["adyen", "b"],
          style: "kebab-case",
        },
      ],
    },
  },
  {
    files: ["**/*.html"],
    extends: [
      angular.configs.templateRecommended,
      angular.configs.templateAccessibility,
    ],
    rules: {},
  },
  {
    // The inline templates of b-drawer and b-modal: the (click) on <dialog> handles backdrop clicks and
    // keyboard users close it with Escape (cancel); <dialog> is natively focusable, so the rule is a false positive.
    files: ["**/bento/drawer.component.ts/*.html", "**/bento/modal.component.ts/*.html"],
    rules: {
      "@angular-eslint/template/interactive-supports-focus": "off",
    },
  },
]);
