/** The existing auth helper treats the backend role `admin` as a super-admin alias. */
export const canReadPlatformReport = (permissions: readonly string[], roles: readonly string[]) =>
  permissions.some(permission => ['*:*:*', 'order:store-order:query'].includes(permission)) &&
  roles.some(role => ['admin', 'super_admin'].includes(role))
