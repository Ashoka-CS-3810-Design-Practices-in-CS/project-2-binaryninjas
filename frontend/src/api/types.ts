export type Role = 'STUDENT' | 'PROFESSOR' | 'RESEARCHER' | 'STAFF' | 'LIBRARIAN';
export interface User { id: number; email: string; fullName: string; role: Role; status: string; memberCode: string; department?: string; dailyPageGoal: number; }
export interface BookCard {
  id: number; title: string; status: string; authors: string[]; subjects: string[]; editions: number;
  totalCopies: number; availableCopies: number; yearMin?: number; yearMax?: number; callNumber?: string; coverUrl?: string | null;
  score?: number; reasons?: string[]; label?: string; addedAt?: string;
}
export interface Copy { id: number; barcode: string; callNumber?: string; accessionDate?: string; shelfLocation?: string; status: CopyStatus; source: string; dueAt?: string; }
export type CopyStatus = 'AVAILABLE' | 'ON_LOAN' | 'RESERVED' | 'WITHDRAWN';
export interface Edition {
  id: number; isbn13?: string; isbnRaw?: string; editionLabel?: string; publisher?: string; publicationYear?: number; queueLength: number;
  copies: Copy[]; counts: Record<CopyStatus, number>;
  myHold?: { id: number; status: string; position: number; expiresAt?: string } | null; myLoan?: { id: number; dueAt: string } | null;
}
export interface BookDetail {
  id: number; title: string; description?: string; status: string; coverUrl?: string | null; createdAt: string;
  authors: { id: number; name: string }[]; subjects: { id: number; name: string; ddcCode?: string }[];
  editions: Edition[]; inWishlist: boolean; publicLists: { id: number; title: string; ownerName: string }[];
  moreByAuthor: BookCard[]; similar: BookCard[];
}
export interface Loan {
  id: number; status: string; borrowedAt: string; dueAt: string; returnedAt?: string; barcode: string; callNumber?: string;
  bookId: number; title: string; authors?: string; overdue: number | boolean; daysOverdue: number; fine?: number; fineStatus?: string;
  accruingFine?: number; userName?: string; memberCode?: string; userId?: number; userRole?: string;
}
export interface Hold {
  id: number; status: string; seqNo: number; placedAt: string; readyAt?: string; expiresAt?: string; closedAt?: string;
  editionId: number; isbn13?: string; editionLabel?: string; bookId: number; title: string; authors?: string;
  readyBarcode?: string; position?: number; queueLength: number;
}
export interface Notification { id: number; type: string; title: string; message: string; link?: string; isRead: boolean | number; createdAt: string; }
export interface ListSummary {
  id: number; title: string; description?: string; visibility: 'PRIVATE' | 'SHARED' | 'PUBLIC'; courseId?: number; courseCode?: string; courseName?: string;
  ownerId: number; ownerName: string; ownerRole: string; updatedAt: string; bookCount: number; memberCount: number; myRole?: string | null;
  previewCovers: { id: number; title: string; coverUrl?: string }[];
}
export interface Subject { id: number; name: string; ddcCode?: string; books?: number; }
export interface Goal {
  goal: number; todayPages: number; completedToday: boolean; remaining: number; streak: number; bestStreak: number; xp: number; level: number; totalPages: number;
  week: { date: string; day: string; pages: number; met: boolean }[]; recent: { id: number; date: string; pages: number; title?: string; bookId?: number }[];
  currentlyReading: { id: number; title: string }[]; justCompleted?: boolean;
}
