import { Badge } from '../ui/Badge';

const STATUS_VARIANT = {
  Applied: 'success',
  'Manual Approval Apply': 'success',
  Applying: 'info',
  Interviewing: 'info',
  'Offer Received': 'success',
  Suggested: 'info',
  'Approval Needed': 'warning',
  Skipped: 'secondary',
  Rejected: 'destructive',
  'Not Selected': 'destructive',
  'Manual User Disapproval': 'destructive',
};

export function StatusBadge({ status }) {
  return <Badge variant={STATUS_VARIANT[status] || 'default'}>{status || 'Unknown'}</Badge>;
}
