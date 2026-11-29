import js from '@eslint/js'
import pluginVue from 'eslint-plugin-vue'
import tseslint from 'typescript-eslint'
import prettier from 'eslint-config-prettier'

/**
 * ESLint 扁平配置（ESLint 9）。
 *
 * 规则取向：只保留能真正挡住错误的规则，不引入风格类规则——
 * 格式统一交给 Prettier，避免两套规则互相打架（因此末尾接 eslint-config-prettier）。
 */
export default tseslint.config(
  {
    ignores: ['dist/**', 'node_modules/**', 'src/**/*.d.ts'],
  },
  js.configs.recommended,
  ...tseslint.configs.recommended,
  ...pluginVue.configs['flat/recommended'],
  {
    files: ['**/*.vue'],
    languageOptions: {
      parserOptions: {
        parser: tseslint.parser,
      },
    },
  },
  {
    files: ['**/*.ts', '**/*.vue'],
    rules: {
      // TS 编译器已检查未定义标识符；ESLint 的 no-undef 不认识 DOM/lib 类型，
      // 同时检查会产生大量误报（typescript-eslint 官方建议关闭）
      'no-undef': 'off',
    },
  },
  {
    rules: {
      // 页面组件名（LoginView / AdminLayout）已足够表意，不强制多词文件名
      'vue/multi-word-component-names': 'off',
      // 显式 any 视为错误：接口边界一律用类型声明
      '@typescript-eslint/no-explicit-any': 'error',
      '@typescript-eslint/no-unused-vars': [
        'error',
        { argsIgnorePattern: '^_', varsIgnorePattern: '^_' },
      ],
      // 安全约束：禁止 v-html 渲染不可信内容
      'vue/no-v-html': 'error',
    },
  },
  prettier,
)
