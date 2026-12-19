import { User } from '@element-plus/icons-vue'
import type { AppManifest } from '@/apps/types'

/** 角色扮演功能包：角色库 / 编辑 / 沉浸会话 / 复盘。 */
export const roleplayApp: AppManifest = {
  id: 'roleplay',
  title: '角色扮演',
  desc: '选择角色，沉浸式情景互动',
  icon: User,
  color: '#9d48ff',
  routeName: 'app-roleplay',
  routePath: '/app/roleplay',
  component: () => import('./views/RoleplayLayout.vue'),
  order: 20,
  children: [
    {
      path: 'library',
      name: 'app-roleplay-library',
      component: () => import('./views/RoleplayLibraryView.vue'),
    },
    {
      path: 'new',
      name: 'app-roleplay-new',
      component: () => import('./views/RoleplayCharacterEditView.vue'),
    },
    {
      path: 'creation',
      name: 'app-roleplay-creation',
      component: () => import('./views/RoleplayCreationView.vue'),
    },
    {
      path: 'workspace',
      name: 'app-roleplay-workspace',
      component: () => import('./views/RoleplayWorkspaceImportView.vue'),
    },
    {
      path: 'character/:characterId',
      name: 'app-roleplay-character',
      component: () => import('./views/RoleplayCharacterView.vue'),
    },
    {
      path: 'character/:characterId/edit',
      name: 'app-roleplay-edit',
      component: () => import('./views/RoleplayCharacterEditView.vue'),
    },
    {
      path: 'session/:sessionId',
      name: 'app-roleplay-session',
      component: () => import('./views/RoleplaySessionView.vue'),
    },
    {
      path: 'session/:sessionId/review',
      name: 'app-roleplay-review',
      component: () => import('./views/RoleplayReviewView.vue'),
    },
  ],
}
