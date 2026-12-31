import { statusColor } from './account-load';

describe('statusColor', () => {
  it('colours each Management API merchant status, and grey for anything else', () => {
    expect(['PreActive', 'Active', 'InactiveWithModifications', 'Inactive', 'Closed'].map(statusColor)).toEqual([
      'orange', 'green', 'orange', 'red', 'red',
    ]);
    expect(['Suspended', 'Pending', 'InactiveWithAccountHolder', 'other', undefined].map(statusColor)).toEqual([
      'grey', 'grey', 'grey', 'grey', 'grey',
    ]);
  });
});
